package com.wenotes.app;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public final class WeReadApiTest {
    private static final UpdateConfiguration.Profile PROFILE =
            new UpdateConfiguration.Profile("1.0.5", UpdateConfiguration.ADAPTER, 2, 20);

    @Test
    public void requestsUseApprovedVersionAndPreserveFlatPagination() throws Exception {
        JSONObject parameters = new JSONObject().put("count", 100).put("lastSort", 123L)
                .put("skill_version", "9.9.9").put("api_name", "/wrong");
        JSONObject body = WeReadApi.request("/user/notebooks", parameters, PROFILE);
        assertEquals("1.0.5", body.getString("skill_version"));
        assertEquals("/user/notebooks", body.getString("api_name"));
        assertEquals(20, body.getInt("count"));
        assertEquals(123L, body.getLong("lastSort"));
        assertFalse(body.has("params"));
        assertEquals(100, parameters.getInt("count"));
    }

    @Test
    public void advisoryUpgradeKeepsSuccessfulDataWithoutRetry() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        JSONArray books = new JSONArray().put(new JSONObject().put("bookId", "123"));
        JSONObject response = new JSONObject().put("books", books)
                .put("upgrade_info", new JSONObject().put("latest_version", "1.0.6"));
        WeReadApi api = new WeReadApi(() -> PROFILE, body -> {
            requests.incrementAndGet();
            return new WeReadApi.Response(200, response);
        });

        assertSame(books, api.call("/shelf/sync", new JSONObject()).getJSONArray("books"));
        assertEquals(1, requests.get());
    }

    @Test
    public void upgradeNoticeDoesNotMaskHttpOrBusinessErrors() throws Exception {
        JSONObject response = new JSONObject().put("errcode", 401).put("errmsg", "密钥无效")
                .put("upgrade_info", new JSONObject().put("latest_version", "1.0.6"));
        AtomicInteger requests = new AtomicInteger();
        for (int status : new int[]{401, 200}) {
            WeReadApi api = new WeReadApi(() -> PROFILE, body -> {
                requests.incrementAndGet();
                return new WeReadApi.Response(status, response);
            });
            Exception error = assertThrows(IllegalStateException.class,
                    () -> api.call("/shelf/sync", new JSONObject()));
            assertTrue(error.getMessage().contains("密钥无效"));
            assertTrue(error.getMessage().contains(status == 401 ? "HTTP 401" : "(401)"));
        }
        assertEquals(2, requests.get());
    }

    @Test
    public void nullUpgradeFieldDoesNotBlockSuccessfulResponse() throws Exception {
        WeReadApi api = new WeReadApi(() -> PROFILE, body -> new WeReadApi.Response(200,
                new JSONObject().put("upgrade_info", JSONObject.NULL).put("books", new JSONArray())));
        assertTrue(api.call("/shelf/sync", new JSONObject()).has("books"));
    }

    @Test
    public void rateLimitReportsOnlyEndpointAndDoesNotRetry() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        WeReadApi api = new WeReadApi(() -> PROFILE, body -> {
            requests.incrementAndGet();
            return new WeReadApi.Response(499, new JSONObject().put("errmsg", "请求频率超限"));
        });
        Exception failure = assertThrows(IllegalStateException.class, () ->
                api.call("/review/list/mine", new JSONObject().put("bookid", "private")));
        assertEquals("/review/list/mine · HTTP 499：请求频率超限", failure.getMessage());
        assertEquals(1, requests.get());
    }

    @Test
    public void spacingWaitsBetweenStartsAndHonorsCancellation() throws Exception {
        WeReadApi.RequestSpacing spacing = new WeReadApi.RequestSpacing(25);
        long before = System.nanoTime();
        spacing.await();
        spacing.await();
        assertTrue(System.nanoTime() - before >= 25_000_000L);
        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedException.class, spacing::await);
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    public void interruptedSyncDoesNotMakeRequest() {
        AtomicInteger requests = new AtomicInteger();
        WeReadApi api = new WeReadApi(() -> PROFILE, body -> {
            requests.incrementAndGet();
            return new WeReadApi.Response(200, new JSONObject());
        });
        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedException.class, () -> api.call("/shelf/sync", new JSONObject()));
            assertEquals(0, requests.get());
        } finally {
            Thread.interrupted();
        }
    }
}
