package de.aikanet.reviews.importing;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SyntheticJsonTest {

    @Test
    void acceptsVersionedInputWithOptionalFieldsOmitted() {
        var records = SyntheticJson.parse("""
                {"schemaVersion":1,"reviews":[{"sourceId":"synthetic-store","rating":5}]}
                """);
        assertEquals(1, records.size());
        assertEquals("synthetic-store", records.getFirst().sourceId());
        assertEquals(5, records.getFirst().rating());
    }

    @Test
    void rejectsUnknownOrRepeatedFieldsAndInvalidTypes() {
        for (String invalid : new String[]{
                "{}",
                "{\"schemaVersion\":1,\"schemaVersion\":1,\"reviews\":[]}",
                "{\"schemaVersion\":4294967297,\"reviews\":[]}",
                "{\"schemaVersion\":1,\"reviews\":[{\"unknown\":true}]}",
                "{\"schemaVersion\":1,\"reviews\":[{\"rating\":1.0}]}",
                "{\"schemaVersion\":1,\"reviews\":[{\"rating\":11}]}",
                "{\"schemaVersion\":1,\"reviews\":[{\"text\":null}]}",
                "{\"schemaVersion\":1,\"reviews\":[]}{}",
                "{\"schemaVersion\":1,\"reviews\":[1]}",
                "{\"schemaVersion\":1,\"reviews\":[{\"text\":\"unfinished"
        }) {
            assertThrows(RuntimeException.class, () -> SyntheticJson.parse(invalid));
        }
    }

    @Test
    void rejectsFileSizeMalformedUtf8AndTextOrRecordLimits(@TempDir Path temp) throws Exception {
        Path file = temp.resolve("batch.json");
        Files.write(file, new byte[SyntheticJson.MAX_FILE_BYTES + 1]);
        assertThrows(java.io.IOException.class, () -> SyntheticJson.read(file));
        Files.write(file, new byte[]{(byte) 0xC3, 0x28});
        assertThrows(java.io.IOException.class, () -> SyntheticJson.read(file));
        assertThrows(java.io.IOException.class, () -> SyntheticJson.read(temp));
        assertThrows(RuntimeException.class, () -> SyntheticJson.parse(
                "{\"schemaVersion\":1,\"reviews\":[{\"text\":\"" + "a".repeat(16_385) + "\"}]}"));
        assertThrows(RuntimeException.class, () -> SyntheticJson.parse(
                "{\"schemaVersion\":1,\"reviews\":[" + "{},".repeat(5_000) + "{}]}"));
    }
}
