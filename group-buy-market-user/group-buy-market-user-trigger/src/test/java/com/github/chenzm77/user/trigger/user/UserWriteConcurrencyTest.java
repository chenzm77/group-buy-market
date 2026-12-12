package com.github.chenzm77.user.trigger.user;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.user.api.dto.AddAddressRequestDTO;
import com.github.chenzm77.user.api.dto.AddressIdRequestDTO;
import com.github.chenzm77.user.api.dto.BanUserRequestDTO;
import com.github.chenzm77.user.api.dto.UpdateAddressRequestDTO;
import com.github.chenzm77.user.api.dto.UpdateProfileRequestDTO;
import com.github.chenzm77.user.app.config.UserProfileProperties;
import com.github.chenzm77.user.app.user.UserApplicationService;
import com.github.chenzm77.user.app.user.AccountBanTransaction;
import com.github.chenzm77.user.infrastructure.adapter.outbox.OutboxDispatcher;
import com.github.chenzm77.user.infrastructure.adapter.outbox.OutboxIntegrationMessagePublisher;
import com.github.chenzm77.user.infrastructure.adapter.outbox.OutboxRepository;
import com.github.chenzm77.user.infrastructure.adapter.outbox.OutboxWriter;
import com.github.chenzm77.user.infrastructure.dao.mapper.MqOutboxMapper;
import com.github.chenzm77.user.app.acl.AccountBanSynchronizer;
import com.github.chenzm77.user.domain.user.model.entity.AddressEntity;
import com.github.chenzm77.user.domain.user.model.entity.UserEntity;
import com.github.chenzm77.user.domain.user.service.impl.AddressServiceImpl;
import com.github.chenzm77.user.domain.user.service.impl.UserServiceImpl;
import com.github.chenzm77.user.infrastructure.adapter.repository.AddressRepository;
import com.github.chenzm77.user.infrastructure.adapter.repository.UserRepository;
import com.github.chenzm77.user.infrastructure.dao.mapper.AddressMapper;
import com.github.chenzm77.user.infrastructure.dao.mapper.UserMapper;
import com.github.chenzm77.user.infrastructure.util.segment.SegmentIdGenerator;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 使用真实应用事务、领域服务和 Mapper；H2 验证并发结果与回滚，不替代 MySQL 验收。 */
class UserWriteConcurrencyTest {
    private static final long USER_ID = 1L;
    private final ExecutorService requests = Executors.newFixedThreadPool(8);
    private final UserRepository users = spy(new UserRepository());
    private final AddressRepository addresses = spy(new AddressRepository());
    private final AccountBanSynchronizer accountBanSynchronizer = mock(AccountBanSynchronizer.class);
    private AnnotationConfigApplicationContext context;
    private JdbcTemplate jdbc;
    private UserApplicationService application;

    @BeforeEach
    void setUp() throws Exception {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:user_" + UUID.randomUUID()
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=5000");
        jdbc = new JdbcTemplate(dataSource);
        String ddl = Files.readString(Path.of(System.getProperty("basedir", "."))
                .resolve("../docs/sql/v1.0/V100__user_schema.sql").normalize());
        for (String table : List.of("t_user", "t_address", "mq_outbox")) {
            int start = ddl.indexOf("CREATE TABLE IF NOT EXISTS " + table);
            jdbc.execute(ddl.substring(start, ddl.indexOf(';', start))
                    .replace(" CHARACTER SET ascii", "")
                    .replaceAll("ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='[^']*'", ""));
        }
        insertUser(USER_ID, "13800138000");

        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setMapperLocations(new ClassPathResource("mybatis/mapper/UserMapper.xml"),
                new ClassPathResource("mybatis/mapper/AddressMapper.xml"),
                new ClassPathResource("mybatis/mapper/MqOutboxMapper.xml"));
        SqlSessionTemplate sql = new SqlSessionTemplate(factory.getObject());
        SegmentIdGenerator ids = mock(SegmentIdGenerator.class);
        AtomicLong sequence = new AtomicLong(1000);
        when(ids.nextId(anyString())).thenAnswer(invocation -> sequence.incrementAndGet());

        context = new AnnotationConfigApplicationContext();
        context.register(TransactionConfiguration.class);
        context.registerBean(DataSource.class, () -> dataSource);
        context.registerBean("transactionManager", DataSourceTransactionManager.class,
                () -> new DataSourceTransactionManager(dataSource));
        context.registerBean(MqOutboxMapper.class, () -> sql.getMapper(MqOutboxMapper.class));
        context.getBeanFactory().registerSingleton("outboxDispatcher", mock(OutboxDispatcher.class));
        context.register(AccountBanTransaction.class, OutboxWriter.class, OutboxRepository.class,
                OutboxIntegrationMessagePublisher.class);
        context.registerBean(UserMapper.class, () -> sql.getMapper(UserMapper.class));
        context.registerBean(AddressMapper.class, () -> sql.getMapper(AddressMapper.class));
        context.registerBean(SegmentIdGenerator.class, () -> ids);
        context.registerBean(UserRepository.class, () -> users);
        context.registerBean(AccountBanSynchronizer.class, () -> accountBanSynchronizer);
        context.registerBean(AddressRepository.class, () -> addresses);
        context.register(UserServiceImpl.class, AddressServiceImpl.class,
                UserProfileProperties.class, UserApplicationService.class);
        context.refresh();
        application = context.getBean(UserApplicationService.class);
    }

    @AfterEach
    void tearDown() throws InterruptedException {
        requests.shutdownNow();
        assertTrue(requests.awaitTermination(10, TimeUnit.SECONDS));
        if (context != null) context.close();
        if (jdbc != null) jdbc.execute("SHUTDOWN");
    }

    @Test
    void aFailedBanPublicationCanBeRetriedAfterTheDatabaseCommit() {
        String publicUserId = jdbc.queryForObject("SELECT public_user_id FROM t_user WHERE id = ?",
                String.class, USER_ID);
        var request = BanUserRequestDTO.builder().publicUserId(publicUserId).build();
        var attempts = new AtomicInteger();
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(jdbc.queryForObject("SELECT status FROM t_user WHERE id = ?", Integer.class, USER_ID))
                    .isZero();
            if (attempts.incrementAndGet() == 1) {
                throw new IllegalStateException("Auth unavailable");
            }
            return null;
        }).when(accountBanSynchronizer).synchronize(USER_ID);

        assertThatThrownBy(() -> application.banUser(42L, request)).hasMessage("Auth unavailable");
        assertThat(jdbc.queryForObject("SELECT payload_json FROM mq_outbox WHERE tag='UserBanned' AND status='PENDING'",
                String.class)).contains("\"userId\":1");
        application.banUser(42L, request);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM mq_outbox", Integer.class)).isOne();

        verify(users).banUser(USER_ID);
        verify(accountBanSynchronizer, times(2)).synchronize(USER_ID);
    }

    @Test
    void concurrentFirstAddressesProduceExactlyOneDefault() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> pending = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            pending.add(requests.submit(() -> {
                assertTrue(start.await(5, TimeUnit.SECONDS));
                return application.addAddress(USER_ID, newAddress());
            }));
        }
        start.countDown();
        for (Future<?> request : pending) request.get(10, TimeUnit.SECONDS);

        assertThat(countAddresses()).isEqualTo(8);
        assertThat(countDefaults()).isEqualTo(1);
    }

    @Test
    void concurrentDefaultSwitchesAreSerialized() throws Exception {
        long first = addAddress();
        long second = addAddress();

        withContendedUserLock(
                () -> application.setDefaultAddress(USER_ID, addressId(first)),
                () -> application.setDefaultAddress(USER_ID, addressId(second)));

        assertThat(countDefaults()).isEqualTo(1);
        assertThat(defaultAddressId()).isEqualTo(second);
    }

    @Test
    void editingOldDefaultAfterSwitchDoesNotRestoreItsDefaultFlag() throws Exception {
        long first = addAddress();
        long second = addAddress();

        withContendedUserLock(
                () -> application.setDefaultAddress(USER_ID, addressId(second)),
                () -> application.updateAddress(USER_ID, UpdateAddressRequestDTO.builder()
                        .addressId(first).receiverName("新收件人").build()));

        assertThat(countDefaults()).isEqualTo(1);
        assertThat(defaultAddressId()).isEqualTo(second);
        assertThat(jdbc.queryForObject("SELECT receiver_name FROM t_address WHERE id=?",
                String.class, first)).isEqualTo("新收件人");
    }

    @Test
    void concurrentNicknameAndAvatarChangesBothSurvive() throws Exception {
        withContendedUserLock(
                () -> application.updateProfile(USER_ID,
                        UpdateProfileRequestDTO.builder().nickname("新昵称").build()),
                () -> application.updateProfile(USER_ID,
                        UpdateProfileRequestDTO.builder().avatar("new-avatar").build()));

        UserEntity result = users.queryUserById(USER_ID);
        assertThat(result.getNickname()).isEqualTo("新昵称");
        assertThat(result.getAvatar()).isEqualTo("new-avatar");
    }

    @Test
    void deletingTargetBeforeDefaultSwitchReturnsNotFoundWithoutClearingOldDefault() throws Exception {
        long first = addAddress();
        long second = addAddress();

        withContendedUserLock(
                () -> application.deleteAddress(USER_ID, addressId(second)),
                () -> assertThatThrownBy(() -> application.setDefaultAddress(USER_ID, addressId(second)))
                        .isInstanceOfSatisfying(AppException.class,
                                error -> assertThat(error.getCode()).isEqualTo("2001")));

        assertThat(countAddresses()).isEqualTo(1);
        assertThat(defaultAddressId()).isEqualTo(first);
    }

    @Test
    void zeroRowDefaultUpdateRollsBackClearingOldDefault() {
        long first = addAddress();
        long second = addAddress();
        doReturn(false).when(addresses).setDefault(second, USER_ID);

        assertThatThrownBy(() -> application.setDefaultAddress(USER_ID, addressId(second)))
                .isInstanceOf(AppException.class);

        assertThat(countDefaults()).isEqualTo(1);
        assertThat(defaultAddressId()).isEqualTo(first);
    }

    @Test
    void databaseFailureRollsBackClearingOldDefault() {
        long first = addAddress();
        long second = addAddress();
        doThrow(new DataAccessResourceFailureException("simulated write failure"))
                .when(addresses).setDefault(second, USER_ID);

        assertThatThrownBy(() -> application.setDefaultAddress(USER_ID, addressId(second)))
                .isInstanceOf(DataAccessResourceFailureException.class);

        assertThat(defaultAddressId()).isEqualTo(first);
    }

    @Test
    void ordinaryAddressSqlCannotChangeDefaultFlag() {
        long first = addAddress();
        long second = addAddress();
        addresses.update(AddressEntity.builder().id(second).userId(USER_ID)
                .receiverName("新收件人").isDefault(1).build());

        assertThat(countDefaults()).isEqualTo(1);
        assertThat(defaultAddressId()).isEqualTo(first);
    }

    @Test
    void profileSqlCannotRewritePhoneRoleOrStatus() {
        UserEntity stale = users.queryUserById(USER_ID);
        stale.setPhone("13900139000");
        stale.setRole("ADMIN");
        stale.setStatus(0);
        stale.setNickname("新昵称");
        users.updateProfile(stale);

        UserEntity result = users.queryUserById(USER_ID);
        assertThat(result.getNickname()).isEqualTo("新昵称");
        assertThat(result.getPhone()).isEqualTo("13800138000");
        assertThat(result.getRole()).isEqualTo("USER");
        assertThat(result.getStatus()).isEqualTo(1);
    }

    @Test
    void deletingDefaultStillAllowsRemainingAddressesWithoutDefault() {
        long first = addAddress();
        addAddress();
        application.deleteAddress(USER_ID, addressId(first));

        assertThat(countAddresses()).isEqualTo(1);
        assertThat(countDefaults()).isZero();
    }

    @Test
    void anotherUsersAddressCannotBecomeDefault() {
        long first = addAddress();
        insertUser(2L, "13900139000");
        long foreign = application.addAddress(2L, newAddress()).getId();

        assertThatThrownBy(() -> application.setDefaultAddress(USER_ID, addressId(foreign)))
                .isInstanceOfSatisfying(AppException.class,
                        error -> assertThat(error.getCode()).isEqualTo("2001"));

        assertThat(defaultAddressId()).isEqualTo(first);
    }

    @Test
    void concurrentPhoneRegistrationReusesTheSameUser() throws Exception {
        String phone = "13700137000";
        CyclicBarrier bothReadMissing = new CyclicBarrier(2);
        AtomicInteger reads = new AtomicInteger();
        doAnswer(invocation -> {
            Object result = invocation.callRealMethod();
            if (reads.incrementAndGet() <= 2) bothReadMissing.await(5, TimeUnit.SECONDS);
            return result;
        }).when(users).queryUserByPhone(phone);

        Future<Long> first = requests.submit(() -> application.createUserByPhone(phone).getId());
        Future<Long> second = requests.submit(() -> application.createUserByPhone(phone).getId());

        assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(second.get(10, TimeUnit.SECONDS));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM t_user WHERE phone=?", Integer.class, phone))
                .isEqualTo(1);
    }

    private void withContendedUserLock(Runnable first, Runnable second) throws Exception {
        CountDownLatch firstLocked = new CountDownLatch(1);
        CountDownLatch secondAttempted = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        AtomicInteger attempts = new AtomicInteger();
        doAnswer(invocation -> {
            int attempt = attempts.incrementAndGet();
            if (attempt == 2) secondAttempted.countDown();
            Object user = invocation.callRealMethod();
            if (attempt == 1) {
                firstLocked.countDown();
                assertTrue(releaseFirst.await(5, TimeUnit.SECONDS));
            }
            return user;
        }).when(users).queryUserByIdForUpdate(USER_ID);

        Future<?> firstRequest = requests.submit(first);
        Future<?> secondRequest;
        try {
            assertTrue(firstLocked.await(5, TimeUnit.SECONDS));
            secondRequest = requests.submit(second);
            assertTrue(secondAttempted.await(5, TimeUnit.SECONDS));
            assertThrows(TimeoutException.class, () -> secondRequest.get(150, TimeUnit.MILLISECONDS));
        } finally {
            releaseFirst.countDown();
        }
        firstRequest.get(10, TimeUnit.SECONDS);
        secondRequest.get(10, TimeUnit.SECONDS);
    }

    private long addAddress() {
        return application.addAddress(USER_ID, newAddress()).getId();
    }

    private AddAddressRequestDTO newAddress() {
        return AddAddressRequestDTO.builder().receiverName("收件人").receiverPhone("13800138000")
                .province("省").city("市").district("区").detailAddress("街道").build();
    }

    private AddressIdRequestDTO addressId(long id) {
        return AddressIdRequestDTO.builder().addressId(id).build();
    }

    private int countAddresses() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM t_address WHERE user_id=?", Integer.class, USER_ID);
    }

    private int countDefaults() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM t_address WHERE user_id=? AND is_default=1",
                Integer.class, USER_ID);
    }

    private long defaultAddressId() {
        return jdbc.queryForObject("SELECT id FROM t_address WHERE user_id=? AND is_default=1",
                Long.class, USER_ID);
    }

    private void insertUser(long id, String phone) {
        jdbc.update("INSERT INTO t_user (id, public_user_id, phone, nickname, avatar) VALUES (?, ?, ?, ?, ?)",
                id, UUID.randomUUID().toString().replace("-", ""), phone, "原昵称", "old-avatar");
    }

    @TestConfiguration
    @EnableTransactionManagement(proxyTargetClass = true)
    static class TransactionConfiguration {
    }

    @Test
    void banRollsBackIfTheOutboxCannotBeWritten() {
        String publicId = jdbc.queryForObject("SELECT public_user_id FROM t_user WHERE id = ?", String.class, USER_ID);
        jdbc.execute("DROP TABLE mq_outbox");
        var request = BanUserRequestDTO.builder().publicUserId(publicId).build();
        assertThatThrownBy(() -> application.banUser(42L, request))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(jdbc.queryForObject("SELECT status FROM t_user WHERE id = ?", Integer.class, USER_ID)).isOne();
        org.mockito.Mockito.verifyNoInteractions(accountBanSynchronizer);
    }
}
