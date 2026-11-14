package com.sibitv.admin;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import org.json.JSONObject;
import java.util.*;

final class FolderScanner {
    static final class Entry {
        final Uri uri; final String name; final int[] episode; final boolean subtitle;
        Entry(Uri uri, String name, int[] episode, boolean subtitle) { this.uri=uri; this.name=name; this.episode=episode; this.subtitle=subtitle; }
    }
    static List<Entry> scan(Context context, Uri tree) throws Exception {
        return scan(context,tree,true,true);
    }
    static List<Entry> scan(Context context, Uri tree, boolean recursive, boolean subtitles) throws Exception {
        List<Entry> result = new ArrayList<>();
        walk(context, tree, DocumentsContract.getTreeDocumentId(tree), "", result, new HashSet<>(), 0, recursive, subtitles);
        return result;
    }
    private static void walk(Context context, Uri tree, String id, String prefix, List<Entry> out, Set<String> visited, int depth, boolean recursive, boolean subtitles) throws Exception {
        if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException("Cancelled");
        if (depth > 20 || !visited.add(id)) return;
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id);
        try (Cursor c = context.getContentResolver().query(children, new String[]{"document_id", "_display_name", "mime_type"}, null, null, null)) {
            if (c == null) throw new java.io.IOException("The selected folder cannot be read.");
            while (c.moveToNext()) {
                String doc = c.getString(0), name = c.getString(1), mime = c.getString(2);
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) { if(recursive) walk(context, tree, doc, prefix + name + "/", out, visited, depth + 1, recursive, subtitles); continue; }
                String lower = name.toLowerCase(Locale.ROOT);
                boolean subtitle = lower.matches(".*\\.(srt|vtt|ass|ssa|sub)$");
                if (!(mime != null && mime.startsWith("video/")) && !lower.matches(".*\\.(mkv|mp4|m4v|avi|mov|ts|m2ts|webm)$") && !subtitle) continue;
                if(subtitle && !subtitles) continue;
                out.add(new Entry(DocumentsContract.buildDocumentUriUsingTree(tree, doc), prefix + name, EpisodeMatcher.match(prefix + name), subtitle));
                if (out.size() > 10000) throw new java.io.IOException("This folder contains too many files. Choose a smaller folder.");
            }
        }
    }
}
