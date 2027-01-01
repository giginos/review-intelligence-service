package de.aikanet.reviews.dashboard;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class DashboardControllerTest {

    @Test
    void rejectsMalformedOrOutOfRangeIdsBeforeReadingResults() {
        var controller = new DashboardController(_ -> fail("Unexpected database read"));
        assertEquals(HttpStatus.BAD_REQUEST, controller.result("-1").getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, controller.result("01").getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, controller.result("9223372036854775808").getStatusCode());
    }

    @Test
    void returnsNotFoundForUnavailableResultAndGenericFailureForOperationalErrors() {
        var controller = new DashboardController(id -> {
            assertEquals(Long.MAX_VALUE, id);
            return Optional.empty();
        });
        assertEquals(HttpStatus.NOT_FOUND, controller.result(Long.toString(Long.MAX_VALUE)).getStatusCode());
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, controller.unavailable().getStatusCode());
    }

    @Test
    void servesOnlyTheDeclaredDashboardAssetsWithExplicitTypes() {
        var controller = new DashboardController(_ -> fail("Unexpected database read"));
        assertEquals("text/html;charset=UTF-8", controller.page().getHeaders().getContentType().toString());
        assertEquals("text/css;charset=UTF-8", controller.stylesheet().getHeaders().getContentType().toString());
        assertEquals("text/javascript;charset=UTF-8", controller.script().getHeaders().getContentType().toString());
        assertTrue(controller.script().getBody().exists());
    }
}
