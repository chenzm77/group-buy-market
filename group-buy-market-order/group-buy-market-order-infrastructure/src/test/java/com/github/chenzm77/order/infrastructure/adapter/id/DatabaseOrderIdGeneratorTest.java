package com.github.chenzm77.order.infrastructure.adapter.id;

import com.github.chenzm77.order.infrastructure.dao.mapper.OrderIdAllocMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DatabaseOrderIdGeneratorTest {

    @Mock private OrderIdAllocMapper mapper;
    private DatabaseOrderIdGenerator generator;

    @BeforeEach
    void setUp() throws Exception {
        generator = new DatabaseOrderIdGenerator();
        java.lang.reflect.Field field = DatabaseOrderIdGenerator.class.getDeclaredField("orderIdAllocMapper");
        field.setAccessible(true);
        field.set(generator, mapper);
    }

    @Test
    void allocate_usesLastInsertIdRegardlessOfAffectedRows() {
        when(mapper.insertAlloc(eq("r1"), anyLong())).thenReturn(0);
        when(mapper.selectLastInsertId()).thenReturn(10001L);
        assertEquals(Long.valueOf(10001L), generator.allocate("r1"));

        when(mapper.insertAlloc(eq("r2"), anyLong())).thenReturn(2);
        when(mapper.selectLastInsertId()).thenReturn(10002L);
        assertEquals(Long.valueOf(10002L), generator.allocate("r2"));
    }

    @Test
    void allocate_rejectsMissingLastInsertId() {
        when(mapper.selectLastInsertId()).thenReturn(0L);
        assertThrows(IllegalStateException.class, () -> generator.allocate("r1"));
    }
}
