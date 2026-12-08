package com.github.chenzm77.goods.domain.activity.service.impl;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.goods.domain.activity.model.aggregate.Activity;
import com.github.chenzm77.goods.domain.activity.repository.ActivityRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class ActivityDomainServiceImplTest {
    private final ActivityRepository repository = mock(ActivityRepository.class);
    private final ActivityDomainServiceImpl service = new ActivityDomainServiceImpl();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "activityRepository", repository);
    }

    @Test
    void enablingOverlappingActivityIsRejectedBeforeWriting() {
        Activity draft = Activity.builder().id(10L).spuId(100L).status(Activity.INITIALIZING)
                .startTime(150L).endTime(200L).build();
        when(repository.findById(10L)).thenReturn(draft);
        when(repository.lockSpu(100L)).thenReturn(true);
        when(repository.hasOverlappingEnabledActivity(draft)).thenReturn(true);

        assertThrows(AppException.class, () -> service.finishInitialization(10L, 1));

        var steps = inOrder(repository);
        steps.verify(repository).lockSpu(100L);
        steps.verify(repository).hasOverlappingEnabledActivity(draft);
        verify(repository, never()).finishInitialization(anyLong(), anyInt());
    }

    @Test
    void enablingNonOverlappingActivityUpdatesStatus() {
        Activity draft = Activity.builder().id(10L).spuId(100L).status(Activity.INITIALIZING)
                .startTime(150L).endTime(200L).build();
        when(repository.findById(10L)).thenReturn(draft);
        when(repository.lockSpu(100L)).thenReturn(true);
        when(repository.finishInitialization(10L, 1)).thenReturn(true);

        assertTrue(service.finishInitialization(10L, 1));
    }
}
