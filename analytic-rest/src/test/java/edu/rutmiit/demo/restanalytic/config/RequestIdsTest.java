package edu.rutmiit.demo.restanalytic.config;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class RequestIdsTest {
    @Test
    void preservesValidUuidAndConvertsToLowercase() {
        assertEquals("11111111-1111-4111-8111-aaaaaaaaaaaa",
                RequestIds.normalize(List.of("11111111-1111-4111-8111-AAAAAAAAAAAA")));
    }

    @Test
    void rejectsShortMalformedOrDuplicatedHeaders() {
        for (List<String> values : List.of(List.<String>of(), List.of("1-1-1-1-1"),
                List.of("11111111-1111-4111-8111-111111111111", "22222222-2222-4222-8222-222222222222"))) {
            String normalized = RequestIds.normalize(values);
            assertDoesNotThrow(() -> UUID.fromString(normalized));
            assertEquals(36, normalized.length());
            assertNotEquals("1-1-1-1-1", normalized);
        }
    }
}
