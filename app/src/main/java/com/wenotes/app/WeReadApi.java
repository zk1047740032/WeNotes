package com.wenotes.app;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

final class WeReadApi implements LibrarySync.Api {
    private static final String URL_STRING = "https://i.weread.qq.com/api/agent/gateway";
    private static final RequestSpacing SPACING = new RequestSpacing(1000);
    interface Profiles { UpdateConfiguration.Profile current(); }
    interface Transport { Response send(JSONObject body) throws Exception; }
    private final Profiles profiles;
    private final Transport transport;

    WeReadApi(String key, Profiles profiles) {
        this(key, profiles, () -> false);
    }

    WeReadApi(String key, Profiles profiles, BooleanSupplier stopped) {
        this(profiles, body -> {
            SPACING.await();
            if (stopped.getAsBoolean()) throw new InterruptedException("Sync stopped");
            return post(key, body);
        });
    }

    // All gateway callers, including IO retries, share the same monotonic start interval.
    static final class RequestSpacing {
        private final long interval;
        private long last;

        RequestSpacing(long millis) { interval = TimeUnit.MILLISECONDS.toNanos(millis); }

        synchronized void await() throws InterruptedException {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            long remaining;
            while (last != 0 && (remaining = interval - (System.nanoTime() - last)) > 0) {
                TimeUnit.NANOSECONDS.sleep(remaining);
            }
            last = System.nanoTime();
        }
    }

    WeReadApi(Profiles profiles, Transport transport) {
        this.profiles = profiles;
        this.transport = transport;
    }

    @Override
    public JSONObject call(String name, JSONObject parameters) throws Exception {
        JSONObject body = request(name, parameters, profiles.current());
        Response response;
        try {
            response = sendWithRetry(body);
        } catch (InterruptedException stopped) {
            throw stopped;
        } catch (Exception error) {
            String reason = error instanceof IOException ? "网络连接失败" : "接口响应异常";
            throw new IllegalStateException(name + " · " + reason, error);
        }
        if (response.code < 200 || response.code >= 300) {
            throw new IllegalStateException(name + " · HTTP " + response.code + "："
                    + message(response.json, "请检查密钥或网络"));
        }
        if (response.json.has("errcode") && response.json.optInt("errcode") != 0) {
            throw new IllegalStateException(name + " · " + message(response.json, "接口错误")
                    + " (" + response.json.optInt("errcode") + ")");
        }
        // The gateway can include an upgrade notice alongside usable business data.
        return response.json;
    }

    private static String message(JSONObject json, String fallback) {
        String value = json.optString("errmsg", fallback);
        return value.length() > 120 || value.contains("wrk-") || value.contains("Bearer ") ? fallback : value;
    }

    private Response sendWithRetry(JSONObject body) throws Exception {
        for (int attempt = 0; ; attempt++) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Sync stopped");
            try {
                return transport.send(body);
            } catch (IOException error) {
                if (attempt == 2 || Thread.currentThread().isInterrupted()) throw error;
                Thread.sleep(400L * (attempt + 1));
            }
        }
    }

    static JSONObject request(String name, JSONObject parameters, UpdateConfiguration.Profile profile)
            throws Exception {
        JSONObject body = new JSONObject();
        if (parameters != null) {
            for (java.util.Iterator<String> keys = parameters.keys(); keys.hasNext();) {
                String field = keys.next();
                if (!"api_name".equals(field) && !"skill_version".equals(field)) {
                    body.put(field, parameters.get(field));
                }
            }
        }
        body.put("api_name", name);
        body.put("skill_version", profile.version);
        if (parameters != null && parameters.has("count")
                && ("/user/notebooks".equals(name) || "/review/list/mine".equals(name))) {
            body.put("count", Math.min(parameters.getInt("count"), profile.pageSize));
        }
        return body;
    }

    private static Response post(String key, JSONObject body) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(URL_STRING).openConnection();
        try {
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            connection.setDoOutput(true);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Authorization", "Bearer " + key);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = connection.getResponseCode();
            InputStream stream = code >= 200 && code < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            if (stream == null) return new Response(code, new JSONObject());
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream input = stream) {
                byte[] buffer = new byte[8192];
                int length;
                while ((length = input.read(buffer)) != -1) bytes.write(buffer, 0, length);
            }
            try {
                return new Response(code, new JSONObject(bytes.toString(StandardCharsets.UTF_8.name())));
            } catch (org.json.JSONException invalid) {
                if (code >= 200 && code < 300) throw invalid;
                return new Response(code, new JSONObject());
            }
        } finally {
            connection.disconnect();
        }
    }

    static final class Response {
        final int code;
        final JSONObject json;
        Response(int code, JSONObject json) { this.code = code; this.json = json; }
    }
}
