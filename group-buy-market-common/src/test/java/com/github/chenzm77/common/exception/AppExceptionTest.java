package com.github.chenzm77.common.exception;

import com.github.chenzm77.common.enums.ErrorCategory;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Modifier;

import static org.junit.jupiter.api.Assertions.*;

class AppExceptionTest {

    @Test
    void carriesExplicitFieldsWithoutInferringCategoryFromCode() {
        AppException error = new AppException("custom-code", "库存不足", ErrorCategory.CONFLICT);
        assertEquals("custom-code", error.getCode());
        assertEquals("库存不足", error.getInfo());
        assertEquals(error.getInfo(), error.getMessage());
        assertEquals(ErrorCategory.CONFLICT, error.getCategory());
    }

    @Test
    void ordinaryTryCatchReceivesTheSameLocalException() {
        AppException error = new AppException("3001", "库存不足", ErrorCategory.CONFLICT);
        assertSame(error, assertThrows(AppException.class, () -> { throw error; }));
    }

    @Test
    void javaSerializationPreservesThePublicContract() throws Exception {
        AppException original = new AppException("3001", "库存不足", ErrorCategory.CONFLICT);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
            output.writeObject(original);
        }
        try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            AppException restored = (AppException) input.readObject();
            assertNotSame(original, restored);
            assertEquals(original.getCode(), restored.getCode());
            assertEquals(original.getInfo(), restored.getInfo());
            assertEquals(original.getCategory(), restored.getCategory());
        }
    }

    @Test
    void cannotBeExtendedAndHasNoServiceSpecificConstructor() {
        assertTrue(Modifier.isFinal(AppException.class.getModifiers()));
        assertEquals(1, AppException.class.getConstructors().length);
        assertArrayEquals(new Class<?>[]{String.class, String.class, ErrorCategory.class},
                AppException.class.getConstructors()[0].getParameterTypes());
    }
}
