package com.github.chenzm77.order.trigger.observability;

import io.opentelemetry.api.metrics.DoubleHistogram;
import io.opentelemetry.api.metrics.DoubleHistogramBuilder;
import io.opentelemetry.api.metrics.LongCounter;
import io.opentelemetry.api.metrics.LongCounterBuilder;
import io.opentelemetry.api.metrics.LongUpDownCounter;
import io.opentelemetry.api.metrics.LongUpDownCounterBuilder;
import io.opentelemetry.api.metrics.Meter;
import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class OrderCreationMetricsTest {

    @Test
    void instrumentsAreCreatedOnceAndEachInvocationOnlyRecordsMeasurements() {
        Meter meter = mock(Meter.class);
        LongCounter requests = mock(LongCounter.class);
        DoubleHistogram duration = mock(DoubleHistogram.class);
        LongUpDownCounter inFlight = mock(LongUpDownCounter.class);
        LongCounterBuilder counterBuilder = mock(LongCounterBuilder.class, RETURNS_SELF);
        DoubleHistogramBuilder histogramBuilder = mock(DoubleHistogramBuilder.class, RETURNS_SELF);
        LongUpDownCounterBuilder upDownBuilder = mock(LongUpDownCounterBuilder.class, RETURNS_SELF);
        when(meter.counterBuilder("order.creation.requests")).thenReturn(counterBuilder);
        when(meter.histogramBuilder("order.creation.duration")).thenReturn(histogramBuilder);
        when(meter.upDownCounterBuilder("order.creation.in_flight")).thenReturn(upDownBuilder);
        when(counterBuilder.build()).thenReturn(requests);
        when(histogramBuilder.build()).thenReturn(duration);
        when(upDownBuilder.build()).thenReturn(inFlight);

        OrderCreationMetrics metrics = new OrderCreationMetrics(meter);
        metrics.requestStarted();
        metrics.requestStarted();
        metrics.requestFinished(0.12);
        metrics.requestFinished(0.34);

        verify(meter).counterBuilder("order.creation.requests");
        verify(meter).histogramBuilder("order.creation.duration");
        verify(meter).upDownCounterBuilder("order.creation.in_flight");
        verify(counterBuilder).setDescription(anyString());
        verify(histogramBuilder).setUnit("s");
        verify(histogramBuilder).setExplicitBucketBoundariesAdvice(anyList());
        verify(requests, times(2)).add(1);
        verify(inFlight, times(2)).add(1);
        verify(inFlight, times(2)).add(-1);
        verify(duration).record(0.12);
        verify(duration).record(0.34);
        verifyNoMoreInteractions(meter, requests, duration, inFlight);
    }
}
