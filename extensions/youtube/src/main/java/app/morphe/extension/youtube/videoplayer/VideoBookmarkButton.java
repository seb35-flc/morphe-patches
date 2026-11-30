package app.morphe.extension.youtube.videoplayer;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputType;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.youtube.patches.LegacyPlayerControlsPatch;
import app.morphe.extension.youtube.patches.VideoInformation;

@SuppressWarnings("unused")
public final class VideoBookmarkButton {
    private static final String PREFS = "morphe_video_bookmarks";
    private static final long DUPLICATE_WINDOW_MS = 3000L;
    private VideoBookmarkButton() {}

    private static final class Bookmark {
        final long timeMs;
        final String videoTitle;
        String label;
        Bookmark(long timeMs, String videoTitle, String label) {
            this.timeMs = timeMs;
            this.videoTitle = videoTitle == null ? "" : videoTitle;
            this.label = label == null ? "" : label;
        }
    }

    public static void initializeButton(View controlsView) {
        try {
            if (LegacyPlayerControlsPatch.RESTORE_OLD_PLAYER_BUTTONS) return;
            PlayerOverlayButton.addButton(controlsView, PlayerIcons.name("morphe_video_bookmark"),
                    view -> save(view.getContext()),
                    view -> { showList(view.getContext()); return true; });
        } catch (Exception ex) {
            app.morphe.extension.shared.Logger.printException(() -> "Video bookmark button init failed", ex);
        }
    }

    public static void initializeLegacyButton(View controlsView) {
        try {
            if (!LegacyPlayerControlsPatch.RESTORE_OLD_PLAYER_BUTTONS) return;
            new LegacyPlayerControlButton(controlsView, "morphe_video_bookmarks_button", null,
                    PlayerIcons.name("morphe_video_bookmark"),
                    () -> LegacyPlayerControlButton.ButtonVisibility.ENABLED,
                    view -> save(view.getContext()),
                    view -> { showList(view.getContext()); return true; });
        } catch (Exception ex) {
            app.morphe.extension.shared.Logger.printException(() -> "Legacy video bookmark button init failed", ex);
        }
    }

    private static SharedPreferences prefs() {
        return Utils.getContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
    private static String videoId() {
        String id = VideoInformation.getVideoId();
        return id == null ? "" : id;
    }
    private static String key(String id) { return "video_" + id; }

    private static List<Bookmark> read(String id) {
        List<Bookmark> result = new ArrayList<>();
        if (id.isEmpty()) return result;
        try {
            JSONArray array = new JSONArray(prefs().getString(key(id), "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) continue;
                long time = item.optLong("time", -1);
                if (time >= 0) result.add(new Bookmark(time, item.optString("title", ""), item.optString("label", "")));
            }
        } catch (JSONException ignored) {}
        Collections.sort(result, Comparator.comparingLong(b -> b.timeMs));
        return result;
    }

    private static void write(String id, List<Bookmark> bookmarks) {
        JSONArray array = new JSONArray();
        for (Bookmark b : bookmarks) {
            JSONObject item = new JSONObject();
            try {
                item.put("time", b.timeMs);
                item.put("title", b.videoTitle);
                item.put("label", b.label);
                array.put(item);
            } catch (JSONException ignored) {}
        }
        prefs().edit().putString(key(id), array.toString()).apply();
    }

    private static void save(Context context) {
        try {
            String id = videoId();
            long time = VideoInformation.getVideoTime();
            if (id.isEmpty() || time < 0) {
                Toast.makeText(context, "Aucune vidéo en cours", Toast.LENGTH_SHORT).show();
                return;
            }
            List<Bookmark> bookmarks = read(id);
            for (Bookmark b : bookmarks) {
                if (Math.abs(b.timeMs - time) <= DUPLICATE_WINDOW_MS) {
                    Toast.makeText(context, "Repère déjà présent à " + format(b.timeMs), Toast.LENGTH_SHORT).show();
                    return;
                }
            }
            bookmarks.add(new Bookmark(time, VideoInformation.getVideoTitle(), ""));
            write(id, bookmarks);
            Toast.makeText(context, "Repère enregistré à " + format(time), Toast.LENGTH_SHORT).show();
        } catch (Exception ex) {
            app.morphe.extension.shared.Logger.printException(() -> "Could not save bookmark", ex);
        }
    }

    private static void showList(Context context) {
        try {
            String id = videoId();
            if (id.isEmpty()) return;
            List<Bookmark> bookmarks = read(id);
            if (bookmarks.isEmpty()) {
                Toast.makeText(context, "Aucun repère pour cette vidéo", Toast.LENGTH_SHORT).show();
                return;
            }
            List<String> rows = new ArrayList<>();
            for (Bookmark b : bookmarks) {
                String name = b.label.trim().isEmpty() ? "Repère" : b.label.trim();
                rows.add(name + "   ·   " + format(b.timeMs));
            }
            ListView list = new ListView(context);
            list.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_list_item_1, rows));
            AlertDialog dialog = new AlertDialog.Builder(context)
                    .setTitle("Repères de la vidéo").setView(list)
                    .setNegativeButton("Fermer", null).create();
            list.setOnItemClickListener((parent, view, position, itemId) -> {
                if (position >= 0 && position < bookmarks.size()) {
                    VideoInformation.seekTo(bookmarks.get(position).timeMs);
                    dialog.dismiss();
                }
            });
            list.setOnItemLongClickListener((parent, view, position, itemId) -> {
                if (position >= 0 && position < bookmarks.size())
                    actions(context, id, bookmarks.get(position));
                return true;
            });
            dialog.show();
        } catch (Exception ex) {
            app.morphe.extension.shared.Logger.printException(() -> "Could not show bookmarks", ex);
        }
    }

    private static void actions(Context context, String id, Bookmark target) {
        new AlertDialog.Builder(context).setTitle(format(target.timeMs))
                .setItems(new String[]{"Renommer", "Supprimer"}, (dialog, which) -> {
                    if (which == 0) rename(context, id, target);
                    else if (which == 1) delete(context, id, target);
                }).setNegativeButton("Annuler", null).show();
    }

    private static void rename(Context context, String id, Bookmark target) {
        EditText input = new EditText(context);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setHint("Nom du repère");
        input.setText(target.label);
        input.setSelection(input.length());
        new AlertDialog.Builder(context).setTitle("Renommer le repère").setView(input)
                .setPositiveButton("Enregistrer", (dialog, which) -> {
                    List<Bookmark> list = read(id);
                    for (Bookmark b : list) if (b.timeMs == target.timeMs) { b.label = input.getText().toString().trim(); break; }
                    write(id, list);
                }).setNegativeButton("Annuler", null).show();
    }

    private static void delete(Context context, String id, Bookmark target) {
        List<Bookmark> list = read(id);
        for (int i = 0; i < list.size(); i++) if (list.get(i).timeMs == target.timeMs) { list.remove(i); break; }
        write(id, list);
        Toast.makeText(context, "Repère supprimé", Toast.LENGTH_SHORT).show();
    }

    private static String format(long ms) {
        long seconds = Math.max(0, ms / 1000);
        long hours = seconds / 3600, minutes = (seconds % 3600) / 60, secs = seconds % 60;
        return hours > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, secs)
                : String.format(Locale.ROOT, "%02d:%02d", minutes, secs);
    }
}
