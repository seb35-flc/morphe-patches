/*
 * Copyright 2026 Morphe.
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to Morphe contributions.
 */
package app.morphe.extension.youtube.videoplayer;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import app.morphe.extension.youtube.patches.LegacyPlayerControlsPatch;
import app.morphe.extension.youtube.patches.VideoInformation;
import app.morphe.extension.youtube.settings.Settings;

@SuppressWarnings("unused")
public final class VideoBookmarkButton {
    private static final String PREFS = "morphe_video_bookmarks";
    private static final long DUPLICATE_WINDOW_MS = 3000L;

    private VideoBookmarkButton() {}

    public static void initializeButton(View controlsView) {
        try {
            if (LegacyPlayerControlsPatch.RESTORE_OLD_PLAYER_BUTTONS || !Settings.VIDEO_BOOKMARK_BUTTON.get()) return;
            PlayerOverlayButton.addButton(
                    controlsView,
                    PlayerIcons.name("morphe_yt_bookmark"),
                    VideoBookmarkButton::addBookmark,
                    view -> { showBookmarks(view); return true; }
            );
        } catch (Exception ignored) {
            // A missing player view must never interrupt playback.
        }
    }

    public static void initializeLegacyButton(View controlsView) {
        try {
            if (!LegacyPlayerControlsPatch.RESTORE_OLD_PLAYER_BUTTONS) return;
            new LegacyPlayerControlButton(
                    controlsView,
                    "morphe_video_bookmark_button",
                    null,
                    "morphe_yt_bookmark",
                    Settings.VIDEO_BOOKMARK_BUTTON,
                    VideoBookmarkButton::addBookmark,
                    view -> { showBookmarks(view); return true; }
            );
        } catch (Exception ignored) {
            // A missing legacy control must never interrupt playback.
        }
    }

    private static void addBookmark(View view) {
        String videoId = VideoInformation.getVideoId();
        long time = VideoInformation.getVideoTime();
        if (videoId == null || videoId.isEmpty() || time < 0) {
            Toast.makeText(view.getContext(), "Video bookmark unavailable", Toast.LENGTH_SHORT).show();
            return;
        }

        Context context = view.getContext().getApplicationContext();
        List<Bookmark> bookmarks = load(context, videoId);
        for (Bookmark bookmark : bookmarks) {
            if (Math.abs(bookmark.time - time) <= DUPLICATE_WINDOW_MS) {
                Toast.makeText(view.getContext(), "Bookmark already exists", Toast.LENGTH_SHORT).show();
                return;
            }
        }

        bookmarks.add(new Bookmark(time, VideoInformation.getVideoTitle(), ""));
        save(context, videoId, bookmarks);
        Toast.makeText(view.getContext(), "Bookmark saved at " + formatTime(time), Toast.LENGTH_SHORT).show();
    }

    private static void showBookmarks(View anchor) {
        final String videoId = VideoInformation.getVideoId();
        if (videoId == null || videoId.isEmpty()) return;
        final Context context = anchor.getContext();
        final List<Bookmark> bookmarks = load(context, videoId);
        if (bookmarks.isEmpty()) {
            Toast.makeText(context, "No bookmarks for this video", Toast.LENGTH_SHORT).show();
            return;
        }

        final ListView listView = new ListView(context);
        final ArrayAdapter<String> adapter = new ArrayAdapter<String>(context, android.R.layout.simple_list_item_1) {
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                TextView row = (TextView) super.getView(position, convertView, parent);
                row.setPadding(24, 18, 24, 18);
                return row;
            }
        };
        for (Bookmark bookmark : bookmarks) adapter.add(bookmark.label.isEmpty()
                ? formatTime(bookmark.time) : bookmark.label + "  ·  " + formatTime(bookmark.time));
        listView.setAdapter(adapter);

        final AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(VideoInformation.getVideoTitle())
                .setView(listView)
                .setNegativeButton(android.R.string.cancel, null)
                .create();

        listView.setOnItemClickListener((parent, row, position, id) -> {
            VideoInformation.seekTo(bookmarks.get(position).time);
            dialog.dismiss();
        });
        listView.setOnItemLongClickListener((parent, row, position, id) -> {
            showBookmarkActions(context, videoId, bookmarks, position, adapter);
            return true;
        });
        dialog.show();
    }

    private static void showBookmarkActions(Context context, String videoId, List<Bookmark> bookmarks,
                                            int position, ArrayAdapter<String> adapter) {
        Bookmark bookmark = bookmarks.get(position);
        new AlertDialog.Builder(context)
                .setItems(new String[]{"Rename", "Delete"}, (dialog, which) -> {
                    if (which == 0) {
                        EditText input = new EditText(context);
                        input.setSingleLine(true);
                        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
                        input.setText(bookmark.label);
                        new AlertDialog.Builder(context)
                                .setTitle("Rename bookmark")
                                .setView(input)
                                .setNegativeButton(android.R.string.cancel, null)
                                .setPositiveButton(android.R.string.ok, (d, w) -> {
                                    bookmark.label = input.getText().toString().trim();
                                    save(context, videoId, bookmarks);
                                    adapter.clear();
                                    for (Bookmark item : bookmarks) adapter.add(item.label.isEmpty()
                                            ? formatTime(item.time) : item.label + "  ·  " + formatTime(item.time));
                                }).show();
                    } else {
                        bookmarks.remove(position);
                        save(context, videoId, bookmarks);
                        adapter.remove(adapter.getItem(position));
                    }
                }).show();
    }

    private static List<Bookmark> load(Context context, String videoId) {
        List<Bookmark> result = new ArrayList<>();
        String json = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(videoId, "[]");
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.getJSONObject(i);
                result.add(new Bookmark(item.optLong("time"), item.optString("title"), item.optString("label")));
            }
        } catch (JSONException ignored) {}
        return result;
    }

    private static void save(Context context, String videoId, List<Bookmark> bookmarks) {
        JSONArray array = new JSONArray();
        try {
            for (Bookmark bookmark : bookmarks) {
                JSONObject item = new JSONObject();
                item.put("time", bookmark.time);
                item.put("title", bookmark.title);
                item.put("label", bookmark.label);
                array.put(item);
            }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(videoId, array.toString()).apply();
        } catch (JSONException ignored) {}
    }

    private static String formatTime(long milliseconds) {
        long seconds = Math.max(0, milliseconds / 1000);
        long hours = seconds / 3600;
        long minutes = (seconds / 60) % 60;
        long remainder = seconds % 60;
        return hours > 0
                ? String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, remainder)
                : String.format(Locale.ROOT, "%02d:%02d", minutes, remainder);
    }

    private static final class Bookmark {
        final long time;
        final String title;
        String label;
        Bookmark(long time, String title, String label) {
            this.time = time;
            this.title = title == null ? "" : title;
            this.label = label == null ? "" : label;
        }
    }
}
