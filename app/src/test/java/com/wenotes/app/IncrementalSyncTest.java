package com.wenotes.app;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class IncrementalSyncTest {
    @Rule public TemporaryFolder files = new TemporaryFolder();
    private static final long NOW = 1_800_000_000_000L;
    private final JSONArray entries = new JSONArray();
    private final List<String> calls = new ArrayList<>();
    private long generation = 1;
    private String fail = "";
    private String thought = "原想法";

    private JSONObject add(String id, int reviews) throws Exception {
        JSONObject book = new JSONObject().put("bookId", id).put("sort", 123)
                .put("noteCount", 1).put("reviewCount", reviews).put("bookmarkCount", 0);
        entries.put(book);
        return book;
    }

    private JSONObject request(String name, JSONObject params) throws Exception {
        String id = params.optString("bookId", params.optString("bookid"));
        calls.add(name + id);
        if (fail.equals(name + id)) throw new IllegalStateException("HTTP 499");
        switch (name) {
            case "/shelf/sync": return new JSONObject().put("books", new JSONArray()
                    .put(new JSONObject().put("bookId", "a").put("readUpdateTime", 987)));
            case "/user/notebooks": return new JSONObject().put("books", entries);
            case "/book/bookmarklist": return new JSONObject().put("updated", new JSONArray()
                    .put(new JSONObject().put("bookmarkId", "m").put("markText", "原文").put("range", "1-2")));
            case "/review/list/mine": return new JSONObject().put("reviews", new JSONArray()
                    .put(new JSONObject().put("review", new JSONObject().put("reviewId", "r")
                            .put("range", "1-2").put("content", thought))));
            default: throw new AssertionError(name);
        }
    }

    private SyncJournal journal() {
        return new SyncJournal(files.getRoot(), generation, () -> generation);
    }

    private LibrarySnapshot run(LibrarySnapshot previous, long last, long now) throws Exception {
        calls.clear();
        LibrarySnapshot result = new LibrarySync(this::request, () -> false, message -> {})
                .fetch(previous, last, now, journal());
        journal().clear();
        return LibrarySnapshot.fromJson(new JSONObject(result.toJson().toString()));
    }

    @Test public void hundredBooksNoChangeAndOneEdit() throws Exception {
        for (int i = 0; i < 100; i++) add("b" + i, i < 50 ? 1 : 0);
        LibrarySnapshot first = run(LibrarySnapshot.empty(), 0, NOW);
        assertEquals(152, calls.size());
        entries.getJSONObject(0).put("book", new JSONObject().put("title", "新书名"));
        LibrarySnapshot same = run(first, NOW, NOW + 1000);
        assertEquals(Arrays.asList("/shelf/sync", "/user/notebooks"), calls);
        assertEquals(150, same.notes.size());
        assertEquals(100, same.highlights.size());
        assertEquals("新书名", same.highlights.get(0).title);
        assertEquals("原想法", same.highlights.get(0).thought);
        entries.getJSONObject(0).put("sort", 456);
        thought = "新想法";
        LibrarySnapshot edited = run(same, NOW + 1000, NOW + 2000);
        assertEquals(Arrays.asList("/shelf/sync", "/user/notebooks", "/book/bookmarklistb0",
                "/review/list/mineb0"), calls);
        assertEquals("新想法", edited.highlights.get(0).thought);
        assertEquals("原想法", edited.highlights.get(1).thought);
    }

    @Test public void countsDeletionAndShelfMembershipAreIndependent() throws Exception {
        JSONObject a = add("a", 1);
        add("b", 1);
        LibrarySnapshot first = run(LibrarySnapshot.empty(), 0, NOW);
        a.put("reviewCount", 0);
        entries.remove(1);
        add("c", 1);
        LibrarySnapshot changed = run(first, NOW, NOW + 1000);
        assertEquals(5, calls.size());
        assertEquals(3, changed.notes.size());
        assertEquals("", changed.highlights.get(0).thought);
        assertEquals("c", changed.books.get(1).id);
        assertFalse(changed.books.get(1).onShelf);
        entries.remove(0);
        LibrarySnapshot removed = run(changed, NOW + 1000, NOW + 2000);
        assertEquals(2, calls.size());
        assertEquals(0, removed.books.get(0).noteCount());
        assertEquals(987, removed.books.get(0).lastReadAt);
        assertEquals(1, removed.highlights.size());
        assertEquals("c", removed.highlights.get(0).bookId);
    }

    @Test public void oldCacheMigratesInSmallBatchesAndRotatesSameCountEdits() throws Exception {
        for (int i = 0; i < 8; i++) add("b" + i, 1);
        JSONObject legacy = run(LibrarySnapshot.empty(), 0, NOW).toJson().put("version", 4);
        JSONArray books = legacy.getJSONArray("books");
        for (int i = 0; i < books.length(); i++) {
            books.getJSONObject(i).remove("notebookSort");
            books.getJSONObject(i).remove("checkedAt");
        }
        entries.getJSONObject(7).put("sort", NOW / 1000 + 1);
        LibrarySnapshot part = run(LibrarySnapshot.fromJson(legacy), NOW, NOW + 2000);
        assertEquals(10, calls.size());
        assertTrue(calls.contains("/review/list/mineb7"));
        assertEquals(16, part.notes.size());
        part = run(part, NOW + 2000, NOW + 3000);
        assertEquals(8, calls.size());
        assertTrue(calls.contains("/review/list/mineb3"));
        part = run(part, NOW + 3000, NOW + 4000);
        assertEquals(4, calls.size());
        thought = "只改文字";
        LibrarySnapshot later = run(part, NOW + 4000, NOW + TimeUnit.DAYS.toMillis(8));
        assertEquals(8, calls.size());
        assertEquals("只改文字", later.highlights.get(0).thought);
        assertEquals("原想法", later.highlights.get(3).thought);
    }

    @Test public void resumesCompletedBooksAfterRestartAndRefetchesChangedCheckpoint() throws Exception {
        add("a", 1);
        JSONObject b = add("b", 1);
        add("c", 1);
        fail = "/review/list/minec";
        LibrarySnapshot original = LibrarySnapshot.empty();
        assertThrows(IllegalStateException.class, () -> run(original, 0, NOW));
        assertTrue(original.notes.isEmpty());
        assertNotNull(journal().read("a"));
        assertNull(journal().read("c"));
        b.put("sort", 456);
        fail = "";
        thought = "重试";
        LibrarySnapshot restored = run(original, 0, NOW + 1000);
        assertEquals(6, calls.size());
        assertFalse(calls.contains("/book/bookmarklista"));
        assertEquals(6, restored.notes.size());
        assertEquals("原想法", restored.highlights.get(0).thought);
        assertEquals("重试", restored.highlights.get(1).thought);
        assertNull(journal().read("a"));
    }

    @Test public void accountSwitchIsolatesDataAndRejectsOldWriters() throws Exception {
        add("a", 1);
        add("b", 1);
        fail = "/book/bookmarklistb";
        assertThrows(IllegalStateException.class, () -> run(LibrarySnapshot.empty(), 0, NOW));
        SyncJournal old = journal();
        LibrarySnapshot a = old.read("a");
        assertNotNull(a);
        generation++;
        assertNull(journal().read("a"));
        assertThrows(CancellationException.class, () -> old.save(a));
        journal().clear();
        assertEquals(0, new java.io.File(files.getRoot(), "sync-pending").list().length);
    }

    @Test public void incompleteOverviewCannotDeleteNotes() {
        assertThrows(IllegalStateException.class, () -> new LibrarySync((name, params) ->
                new JSONObject().put("books", new JSONArray()).put("totalBookCount", 4),
                () -> false, message -> {}).fetch());
    }

    @Test public void invalidResponseIdentifiesEndpointWithoutPrintingPrivateContent() {
        Exception error = assertThrows(IllegalStateException.class, () ->
                new LibrarySync((name, params) -> new JSONObject().put("books", "private"),
                        () -> false, message -> {}).fetch());
        assertEquals("/shelf/sync · 接口数据格式异常", error.getMessage());
    }
}
