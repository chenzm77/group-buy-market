package com.github.chenzm77.user.trigger.logging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.user.domain.user.model.entity.AddressEntity;
import com.github.chenzm77.user.domain.user.model.entity.UserEntity;
import com.github.chenzm77.user.domain.user.repository.IAddressRepository;
import com.github.chenzm77.user.domain.user.repository.IUserRepository;
import com.github.chenzm77.user.domain.user.service.impl.AddressServiceImpl;
import com.github.chenzm77.user.domain.user.service.impl.UserServiceImpl;
import com.github.chenzm77.user.types.common.Constants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 检查实际领域服务的日志级别、业务结果和敏感信息边界，不启动外部组件。 */
class UserBusinessLoggingTest {
    private static final Long USER_ID = 101L;
    private static final Long ADDRESS_ID = 201L;
    private static final String PHONE = "13800138000";
    private static final String PRIVATE_NAME = "private-test-name";
    private static final String PRIVATE_ADDRESS = "private-test-address";
    private static final String PRIVATE_AVATAR = "https://example.invalid/private-avatar";

    private final IUserRepository userRepository = mock(IUserRepository.class);
    private final IAddressRepository addressRepository = mock(IAddressRepository.class);
    private final UserServiceImpl userService = new UserServiceImpl();
    private final AddressServiceImpl addressService = new AddressServiceImpl();
    private final ListAppender<ILoggingEvent> events = new ListAppender<>();
    private final Map<Logger, Level> previousLevels = new HashMap<>();
    private final Map<Logger, Boolean> previousAdditivity = new HashMap<>();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(userService, "userRepository", userRepository);
        ReflectionTestUtils.setField(addressService, "userRepository", userRepository);
        ReflectionTestUtils.setField(addressService, "addressRepository", addressRepository);
        events.start();
        for (Class<?> type : List.of(UserServiceImpl.class, AddressServiceImpl.class)) {
            Logger logger = (Logger) LoggerFactory.getLogger(type);
            previousLevels.put(logger, logger.getLevel());
            previousAdditivity.put(logger, logger.isAdditive());
            logger.setLevel(Level.DEBUG);
            logger.setAdditive(false);
            logger.addAppender(events);
        }
    }

    @AfterEach
    void tearDown() {
        for (Logger logger : previousLevels.keySet()) {
            logger.detachAppender(events);
            logger.setLevel(previousLevels.get(logger));
            logger.setAdditive(previousAdditivity.get(logger));
        }
        events.stop();
    }

    @Test
    void newUserLogsOneInfoEventWithoutPhoneOrProfileContents() {
        when(userRepository.saveUser(any())).thenAnswer(invocation -> {
            UserEntity user = invocation.getArgument(0);
            user.setId(USER_ID);
            return true;
        });

        UserEntity result = userService.createUserByPhone(PHONE, PRIVATE_AVATAR);

        assertThat(result.getId()).isEqualTo(USER_ID);
        assertEvent(Level.INFO, "event=user.created userId=101");
        assertThat(events.list).hasSize(1);
        assertNoPersonalData();
    }

    @Test
    void existingUserIsAQuietDebugReuseRatherThanANewCreation() {
        UserEntity user = user();
        when(userRepository.queryUserByPhone(PHONE)).thenReturn(user);

        assertThat(userService.createUserByPhone(PHONE, PRIVATE_AVATAR)).isSameAs(user);

        assertEvent(Level.DEBUG, "event=user.create.reused userId=101");
        assertThat(events.list).allMatch(event -> event.getLevel() == Level.DEBUG);
        verify(userRepository, never()).saveUser(any());
        assertNoPersonalData();
    }

    @Test
    void concurrentCreationRecoveredByRequeryDoesNotLogSensitiveDatabaseException() {
        UserEntity user = user();
        when(userRepository.queryUserByPhone(PHONE)).thenReturn(null, user);
        when(userRepository.saveUser(any())).thenThrow(
                new DuplicateKeyException("Duplicate entry '" + PHONE + "'"));

        assertThat(userService.createUserByPhone(PHONE, PRIVATE_AVATAR)).isSameAs(user);

        assertEvent(Level.DEBUG, "event=user.create.concurrent_reused userId=101");
        assertThat(events.list).hasSize(1);
        assertNoPersonalData();
    }

    @Test
    void unrecoveredDuplicateKeepsOriginalBusinessExceptionAndLogsSafeWarning() {
        when(userRepository.saveUser(any())).thenThrow(
                new DuplicateKeyException("Duplicate entry '" + PHONE + "'"));

        assertThatThrownBy(() -> userService.createUserByPhone(PHONE, PRIVATE_AVATAR))
                .isInstanceOf(AppException.class)
                .satisfies(error -> assertThat(((AppException) error).getCode()).isEqualTo("1003"));

        assertEvent(Level.WARN, "event=user.create.conflict reason=duplicate_key_without_matching_user");
        assertNoPersonalData();
    }

    @Test
    void profileAndAddressWritesLogIdentifiersButNotTheirContents() {
        when(userRepository.queryUserByIdForUpdate(USER_ID)).thenReturn(user());
        when(userRepository.updateProfile(any())).thenReturn(true);
        when(addressRepository.queryByUserId(USER_ID)).thenReturn(List.of());
        when(addressRepository.queryById(ADDRESS_ID)).thenReturn(address());
        when(addressRepository.save(any())).thenAnswer(invocation -> {
            AddressEntity address = invocation.getArgument(0);
            address.setId(ADDRESS_ID);
            return true;
        });
        when(addressRepository.update(any())).thenReturn(true);
        when(addressRepository.delete(ADDRESS_ID, USER_ID)).thenReturn(true);
        when(addressRepository.setDefault(ADDRESS_ID, USER_ID)).thenReturn(true);

        userService.updateProfile(USER_ID, PRIVATE_NAME, PRIVATE_AVATAR);
        addressService.addAddress(USER_ID, address());
        addressService.updateAddress(USER_ID, ADDRESS_ID, address());
        addressService.deleteAddress(USER_ID, ADDRESS_ID);
        addressService.setDefaultAddress(USER_ID, ADDRESS_ID);

        assertEvent(Level.INFO, "event=user.profile.updated userId=101");
        assertEvent(Level.INFO, "event=user.address.created userId=101 addressId=201 isDefault=1");
        assertEvent(Level.INFO, "event=user.address.updated userId=101 addressId=201");
        assertEvent(Level.INFO, "event=user.address.deleted userId=101 addressId=201");
        assertEvent(Level.INFO, "event=user.address.default_set userId=101 addressId=201");
        assertThat(events.list).hasSize(5).allMatch(event -> event.getLevel() == Level.INFO);
        assertNoPersonalData();
    }

    @Test
    void readOperationsOnlyLogDebugSummariesRatherThanEntitiesOrIdLists() {
        UserEntity user = user();
        when(userRepository.queryUserById(USER_ID)).thenReturn(user);
        when(userRepository.queryUserByPublicId("public-user")).thenReturn(user);
        when(userRepository.queryUserByPhone(PHONE)).thenReturn(user);
        when(userRepository.batchQueryUsers(List.of(USER_ID))).thenReturn(List.of(user));
        when(addressRepository.queryByUserId(USER_ID)).thenReturn(List.of(address()));

        userService.getProfile(USER_ID);
        userService.queryUserById(USER_ID);
        userService.queryUserByPublicId("public-user");
        userService.queryUserByPhone(PHONE);
        userService.batchQueryUsers(List.of(USER_ID));
        addressService.listAddresses(USER_ID);

        assertThat(events.list).hasSize(6).allMatch(event -> event.getLevel() == Level.DEBUG);
        assertEvent(Level.DEBUG, "event=user.batch_queried requestedCount=1 returnedCount=1");
        assertEvent(Level.DEBUG, "event=user.addresses.queried userId=101 returnedCount=1");
        assertNoPersonalData();
    }

    @Test
    void failedWriteDoesNotEmitSuccessOrSwallowTheException() {
        when(userRepository.queryUserByIdForUpdate(USER_ID)).thenReturn(user());
        IllegalStateException failure = new IllegalStateException("simulated database failure");
        when(userRepository.updateProfile(any())).thenThrow(failure);

        assertThatThrownBy(() -> userService.updateProfile(USER_ID, PRIVATE_NAME, PRIVATE_AVATAR))
                .isSameAs(failure);

        // 领域层不重复打印异常，交给已有 RPC 异常 Filter 统一记录和转换。
        assertThat(events.list).isEmpty();
    }

    @Test
    void zeroAffectedRowsWarnAndFailRatherThanReturningSuccess() {
        when(userRepository.queryUserByIdForUpdate(USER_ID)).thenReturn(user());
        when(addressRepository.queryById(ADDRESS_ID)).thenReturn(address());

        assertThatThrownBy(() -> userService.createUserByPhone(PHONE, PRIVATE_AVATAR))
                .isInstanceOf(AppException.class);
        assertThatThrownBy(() -> userService.updateProfile(USER_ID, PRIVATE_NAME, PRIVATE_AVATAR))
                .isInstanceOf(AppException.class);
        assertThatThrownBy(() -> addressService.addAddress(USER_ID, address()))
                .isInstanceOf(AppException.class);
        assertThatThrownBy(() -> addressService.updateAddress(USER_ID, ADDRESS_ID, address()))
                .isInstanceOf(AppException.class);
        assertThatThrownBy(() -> addressService.deleteAddress(USER_ID, ADDRESS_ID))
                .isInstanceOf(AppException.class);
        assertThatThrownBy(() -> addressService.setDefaultAddress(USER_ID, ADDRESS_ID))
                .isInstanceOf(AppException.class);

        assertThat(events.list).hasSize(6).allMatch(event -> event.getLevel() == Level.WARN);
        assertEvent(Level.WARN, "event=user.profile.update_no_rows userId=101");
        assertEvent(Level.WARN, "event=user.address.delete_no_rows userId=101 addressId=201");
        assertNoPersonalData();
    }

    private UserEntity user() {
        return UserEntity.builder().id(USER_ID).phone(PHONE).nickname(PRIVATE_NAME)
                .avatar(PRIVATE_AVATAR).status(Constants.UserStatus.NORMAL).build();
    }

    private AddressEntity address() {
        return AddressEntity.builder().id(ADDRESS_ID).userId(USER_ID).receiverName(PRIVATE_NAME)
                .receiverPhone(PHONE).detailAddress(PRIVATE_ADDRESS).isDefault(0).build();
    }

    private void assertEvent(Level level, String message) {
        assertThat(events.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(level);
            assertThat(event.getFormattedMessage()).isEqualTo(message);
        });
    }

    private void assertNoPersonalData() {
        assertThat(events.list).allSatisfy(event -> {
            assertThat(event.getFormattedMessage())
                    .doesNotContain(PHONE, PRIVATE_NAME, PRIVATE_ADDRESS, PRIVATE_AVATAR);
            assertThat(event.getThrowableProxy()).isNull();
        });
    }
}
