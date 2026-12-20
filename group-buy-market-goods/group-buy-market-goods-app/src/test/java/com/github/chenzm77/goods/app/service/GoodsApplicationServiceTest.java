package com.github.chenzm77.goods.app.service;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.goods.api.dto.IdCommandDTO;
import com.github.chenzm77.goods.api.dto.ActivityCommandDTO;
import com.github.chenzm77.goods.api.dto.ActivityItemCommandDTO;
import com.github.chenzm77.goods.api.dto.CreateSkuCommandDTO;
import com.github.chenzm77.goods.api.dto.CreateSpuCommandDTO;
import com.github.chenzm77.goods.api.dto.SpecKeyDefinitionDTO;
import com.github.chenzm77.goods.api.dto.SpecValueDefinitionDTO;
import com.github.chenzm77.goods.app.integration.outbound.event.ProductChangedEvent;
import com.github.chenzm77.goods.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.goods.app.acl.InventoryStockProvider;
import com.github.chenzm77.goods.domain.activity.model.aggregate.Activity;
import com.github.chenzm77.goods.domain.activity.repository.ActivityRepository;
import com.github.chenzm77.goods.domain.activity.service.ActivityDomainService;
import com.github.chenzm77.goods.domain.activity.service.impl.ActivityDomainServiceImpl;
import com.github.chenzm77.goods.domain.product.model.aggregate.Spu;
import com.github.chenzm77.goods.domain.product.model.entity.Sku;
import com.github.chenzm77.goods.domain.product.service.ProductDomainService;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import com.github.chenzm77.goods.app.port.ProductPublication;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GoodsApplicationServiceTest {
    private final ProductDomainService productDomainService = mock(ProductDomainService.class);
    private final IntegrationMessagePublisher publisher = mock(IntegrationMessagePublisher.class);
    private final ProductPublication publication = mock(ProductPublication.class);
    private GoodsApplicationService service;

    @BeforeEach
    void setUp() {
        reset(productDomainService, publisher);
        service = new GoodsApplicationService();
        ReflectionTestUtils.setField(service, "publication", publication);
        ReflectionTestUtils.setField(service, "productDomainService", productDomainService);
        ReflectionTestUtils.setField(service, "integrationMessagePublisher", publisher);
    }

    @Test
    void createSpuUsesGeneratedIdAndDefinitionsWithoutPersistentIds() {
        when(productDomainService.createSpu(any(Spu.class))).thenReturn(100L);
        CreateSpuCommandDTO command = CreateSpuCommandDTO.builder()
                .spuName("纯棉短袖")
                .specKeys(Collections.singletonList(SpecKeyDefinitionDTO.builder()
                        .specName("颜色")
                        .values(Collections.singletonList(
                                SpecValueDefinitionDTO.builder().specValue("红色").build()))
                        .build()))
                .build();

        Long spuId = service.createSpu(command);

        assertEquals(100L, spuId);
        org.mockito.ArgumentCaptor<Spu> spuCaptor = org.mockito.ArgumentCaptor.forClass(Spu.class);
        verify(productDomainService).createSpu(spuCaptor.capture());
        assertNull(spuCaptor.getValue().getId());
        assertNull(spuCaptor.getValue().getSpecKeys().get(0).getId());
        assertNull(spuCaptor.getValue().getSpecKeys().get(0).getValues().get(0).getId());
        verify(publisher).publish(eq("goods-event-topic"), eq("ProductChanged"), any(),
                eq("100"), eq(null), eq("100"));
    }

    @Test
    void createSkuPassesSelectedValueIdsAndPublishesWithGeneratedSpuContext() {
        when(productDomainService.createSku(any(Sku.class), eq(Arrays.asList(11L, 21L))))
                .thenReturn(500L);
        CreateSkuCommandDTO command = CreateSkuCommandDTO.builder()
                .spuId(100L)
                .specValueIds(Arrays.asList(11L, 21L))
                .price(9900L)
                .build();

        Long skuId = service.createSku(command);

        assertEquals(500L, skuId);
        verify(publication).advanceIndexVersion(100L);
        verify(productDomainService).createSku(any(Sku.class), eq(Arrays.asList(11L, 21L)));
        verify(publisher).publish(eq("goods-event-topic"), eq("ProductChanged"), any(),
                eq("100"), eq(null), eq("100"));
    }

    @Test
    void deleteSkuPublishesForItsActualSpuAndSkipsMissingSku() {
        when(productDomainService.deleteSku(51L)).thenReturn(100L, (Long) null);
        var command = IdCommandDTO.builder().id(51L).spuId(999L).build();
        service.deleteSku(command);
        service.deleteSku(command);
        verify(publisher).publish(eq("goods-event-topic"), eq("ProductChanged"), any(),
                eq("100"), eq(null), eq("100"));
        org.mockito.Mockito.verifyNoMoreInteractions(publisher);
    }

    @Test
    void activityEventsUseTheStoredSpuEvenWhenTheRequestOmitsOrMisstatesIt() {
        ActivityDomainServiceImpl activities = new ActivityDomainServiceImpl();
        ActivityRepository repository = mock(ActivityRepository.class);
        ReflectionTestUtils.setField(activities, "activityRepository", repository);
        ReflectionTestUtils.setField(service, "activityDomainService", activities);
        when(repository.findById(10L)).thenReturn(Activity.builder().id(10L).spuId(100L).status(1).build());

        service.updateActivityItem(ActivityItemCommandDTO.builder()
                .activityId(10L).skuId(51L).spuId(999L).seckillPrice(2900L).build());
        service.deleteActivityItem(ActivityItemCommandDTO.builder().activityId(10L).skuId(51L).build());
        service.deleteActivity(IdCommandDTO.builder().id(10L).spuId(999L).build());

        verify(publication, org.mockito.Mockito.times(3)).advanceIndexVersion(100L);
        ArgumentCaptor<ProductChangedEvent> events = ArgumentCaptor.forClass(ProductChangedEvent.class);
        verify(publisher, org.mockito.Mockito.times(3)).publish(eq("goods-event-topic"), eq("ProductChanged"),
                events.capture(), eq("100"), eq(null), eq("100"));
        assertEquals(List.of("ACTIVITY_ITEM_UPDATED", "ACTIVITY_ITEM_DELETED", "ACTIVITY_DELETED"),
                events.getAllValues().stream().map(ProductChangedEvent::getChangeType).toList());
        assertTrue(events.getAllValues().stream().allMatch(event -> event.getSpuId() == 100L));
    }

    @ParameterizedTest
    @CsvSource({"1,10,20", "2,20,20", "2,21,20", "2,0,20"})
    void creatingAndEditingAnActivityEnforceTheSameRulesEvenWhenDisabled(int groupSize, long start, long end) {
        ActivityCommandDTO command = ActivityCommandDTO.builder().requestId("activity-1").spuId(100L)
                .name("牛奶拼团").startTime(start).endTime(end).groupSize(groupSize).status(0)
                .items(List.of(ActivityItemCommandDTO.builder().skuId(51L).seckillPrice(2900L).totalQuota(20).build()))
                .build();

        assertThrows(AppException.class, () -> service.createActivity(command));
        command.setActivityId(10L);
        assertThrows(AppException.class, () -> service.updateActivity(command));
        verifyNoInteractions(publisher);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(longs = {0, -1})
    void creatingAndEditingAnActivityItemRequireAPositivePrice(Long price) {
        ActivityItemCommandDTO item = ActivityItemCommandDTO.builder()
                .activityId(10L).spuId(100L).skuId(51L).seckillPrice(price).totalQuota(20).build();
        ActivityCommandDTO activity = ActivityCommandDTO.builder().requestId("activity-1").spuId(100L)
                .name("牛奶拼团").startTime(10L).endTime(20L).groupSize(2).items(List.of(item)).build();

        assertThrows(AppException.class, () -> service.createActivity(activity));
        assertThrows(AppException.class, () -> service.createActivityItem(item));
        item.setTotalQuota(null);
        assertThrows(AppException.class, () -> service.updateActivityItem(item));
        verifyNoInteractions(publisher);
    }

    @Test
    void createActivityResumesTheSameDraftAndPublishesOnlyAfterQuotaSucceeds() {
        ActivityDomainService activities = mock(ActivityDomainService.class);
        InventoryStockProvider inventory = mock(InventoryStockProvider.class);
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        ReflectionTestUtils.setField(service, "activityDomainService", activities);
        ReflectionTestUtils.setField(service, "inventoryStockProvider", inventory);
        ReflectionTestUtils.setField(service, "transactionManager", transactions);
        when(transactions.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());

        AtomicReference<Activity> draft = new AtomicReference<>();
        when(activities.findByCreationRequestId("activity-1")).thenAnswer(invocation -> draft.get());
        doAnswer(invocation -> {
            Activity activity = invocation.getArgument(0);
            activity.setId(10L);
            draft.set(activity);
            return null;
        }).when(activities).createActivity(any(Activity.class), eq(1));
        doThrow(new IllegalStateException("Inventory timeout")).doNothing()
                .when(inventory).initializeActivityQuotas(10L, Map.of(51L, 20));
        when(activities.finishInitialization(10L, 1)).thenAnswer(invocation -> {
            draft.get().enable();
            return true;
        });
        ActivityItemCommandDTO item = ActivityItemCommandDTO.builder()
                .skuId(51L).seckillPrice(2900L).totalQuota(20).build();
        ActivityCommandDTO command = ActivityCommandDTO.builder().requestId("activity-1")
                .spuId(100L).name("牛奶拼团").startTime(10L).endTime(20L)
                .groupSize(2).items(List.of(item)).build();

        assertThrows(IllegalStateException.class, () -> service.createActivity(command));
        assertTrue(draft.get().isInitializing());
        verifyNoInteractions(publisher);

        assertEquals(10L, service.createActivity(command));
        assertEquals(10L, service.createActivity(command));
        var steps = inOrder(activities, transactions, inventory, publisher);
        steps.verify(activities).createActivity(any(Activity.class), eq(1));
        steps.verify(transactions).commit(any());
        steps.verify(inventory, org.mockito.Mockito.times(2)).initializeActivityQuotas(10L, Map.of(51L, 20));
        steps.verify(activities).finishInitialization(10L, 1);
        steps.verify(publisher).publish(eq("goods-event-topic"), eq("ProductChanged"), any(),
                eq("100"), eq(null), eq("100"));

        item.setTotalQuota(21);
        assertThrows(AppException.class, () -> service.createActivity(command));
    }

    @Test
    void lastSaleableSkuCannotDisappearFromPublishedProductOrScheduledActivity() {
        when(productDomainService.deleteSku(51L)).thenReturn(100L);
        var request = IdCommandDTO.builder().id(51L).build();
        when(publication.publishedWithoutSku(100L)).thenReturn(true, false);
        assertThrows(AppException.class, () -> service.deleteSku(request));
        when(publication.enabledActivityWithoutSku(100L)).thenReturn(true);
        assertThrows(AppException.class, () -> service.deleteSku(request));
        verifyNoInteractions(publisher);
    }
}
