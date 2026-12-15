package com.wenotes.app;

import org.json.JSONException;
import org.json.JSONObject;

final class ShelfBook {
    final String id;
    final String title;
    final String author;
    final String kind;
    final String cover;
    // Unix seconds from WeRead's reading history; zero means unknown or unread.
    final long lastReadAt;
    final boolean onShelf;
    final int highlightCount;
    final int reviewCount;
    final int bookmarkCount;
    // WeRead's notebook sort value (seconds) and our last detail fetch (milliseconds).
    final long notebookSort;
    final long checkedAt;

    ShelfBook(String id, String title, String author, String kind, boolean onShelf,
              int highlightCount, int reviewCount, int bookmarkCount) {
        this(id, title, author, kind, onShelf, highlightCount, reviewCount, bookmarkCount, "");
    }

    ShelfBook(String id, String title, String author, String kind, boolean onShelf,
              int highlightCount, int reviewCount, int bookmarkCount, String cover) {
        this(id, title, author, kind, onShelf, highlightCount, reviewCount, bookmarkCount, cover, 0);
    }

    ShelfBook(String id, String title, String author, String kind, boolean onShelf,
              int highlightCount, int reviewCount, int bookmarkCount, String cover, long lastReadAt) {
        this(id, title, author, kind, onShelf, highlightCount, reviewCount, bookmarkCount,
                cover, lastReadAt, 0, 0);
    }

    private ShelfBook(String id, String title, String author, String kind, boolean onShelf,
                      int highlightCount, int reviewCount, int bookmarkCount, String cover,
                      long lastReadAt, long notebookSort, long checkedAt) {
        this.id = id;
        this.title = title;
        this.author = author;
        this.kind = kind;
        this.cover = cover;
        this.lastReadAt = lastReadAt;
        this.onShelf = onShelf;
        this.highlightCount = highlightCount;
        this.reviewCount = reviewCount;
        this.bookmarkCount = bookmarkCount;
        this.notebookSort = notebookSort;
        this.checkedAt = checkedAt;
    }

    int noteCount() {
        return highlightCount + reviewCount + bookmarkCount;
    }

    ShelfBook withNotebook(JSONObject entry) {
        JSONObject info = entry.optJSONObject("book");
        return new ShelfBook(id, info == null ? title : info.optString("title", title),
                info == null ? author : info.optString("author", author), kind, onShelf,
                entry.optInt("noteCount"), entry.optInt("reviewCount"), entry.optInt("bookmarkCount"),
                info == null ? cover : info.optString("cover", cover), lastReadAt, entry.optLong("sort"), 0);
    }

    ShelfBook checkedAt(long time) {
        return new ShelfBook(id, title, author, kind, onShelf, highlightCount, reviewCount,
                bookmarkCount, cover, lastReadAt, notebookSort, time);
    }

    JSONObject toJson() throws JSONException {
        return new JSONObject().put("id", id).put("title", title).put("author", author)
                .put("kind", kind).put("onShelf", onShelf).put("highlightCount", highlightCount)
                .put("reviewCount", reviewCount).put("bookmarkCount", bookmarkCount).put("cover", cover)
                .put("lastReadAt", lastReadAt).put("notebookSort", notebookSort).put("checkedAt", checkedAt);
    }

    static ShelfBook fromJson(JSONObject json) {
        return new ShelfBook(json.optString("id"), json.optString("title", "未知书籍"),
                json.optString("author"), json.optString("kind", "book"), json.optBoolean("onShelf"),
                json.optInt("highlightCount"), json.optInt("reviewCount"), json.optInt("bookmarkCount"),
                json.optString("cover"), json.optLong("lastReadAt"),
                json.optLong("notebookSort"), json.optLong("checkedAt"));
    }
}
