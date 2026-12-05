package ru.pearl.walk;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** A separate, bounded conversation record for each named resident. */
final class NpcMemory {
    private static final int MAX_TURNS = 8;
    private static final int MAX_NOTES = 6;
    private static final int MAX_NOTE_LENGTH = 96;
    private static final int MAX_RECORD_LENGTH = 32_768;
    private static final int MAX_FAMILIARITY = 5;

    static final class Snapshot {
        final List<NpcAgent.Exchange> turns;
        final List<String> notes;
        final String placeId;
        final int familiarity;

        Snapshot(Record record) {
            turns = new ArrayList<>(record.turns);
            notes = new ArrayList<>(record.notes);
            placeId = record.placeId;
            familiarity = record.familiarity;
        }
    }

    private static final class Record {
        final ArrayDeque<NpcAgent.Exchange> turns = new ArrayDeque<>(MAX_TURNS);
        final ArrayDeque<String> notes = new ArrayDeque<>(MAX_NOTES);
        String placeId = "";
        int familiarity;
    }

    private final Function<String, String> read;
    private final BiConsumer<String, String> write;
    private final EnumMap<NpcDialogue.Actor, Record> saved = new EnumMap<>(NpcDialogue.Actor.class);

    NpcMemory() {
        this(key -> "", (key, value) -> {});
    }

    NpcMemory(Function<String, String> read, BiConsumer<String, String> write) {
        this.read = read;
        this.write = write;
    }

    synchronized Snapshot recall(NpcDialogue.Actor actor) {
        return new Snapshot(record(actor));
    }

    synchronized void remember(NpcDialogue.Actor actor, String phrase, NpcAgent.Plan reply) {
        remember(actor, phrase, reply, 0);
    }

    synchronized void remember(NpcDialogue.Actor actor, String phrase, NpcAgent.Plan reply, int familiarityChange) {
        Record record = record(actor);
        String player = NpcAgent.clean(phrase);
        String line = NpcAgent.clean(reply.line);
        if (player.isEmpty() || line.isEmpty()) return;
        append(record.turns, new NpcAgent.Exchange(player, line), MAX_TURNS);
        String note = cleanNote(reply.remember);
        // A durable note must be words Denis actually said during this turn.
        if (!note.isEmpty() && player.contains(note)) {
            record.notes.remove(note);
            append(record.notes, note, MAX_NOTES);
        }
        record.familiarity = clampFamiliarity(record.familiarity + familiarityChange);
        write.accept(actor.name(), encode(record));
    }

    synchronized void rememberPlace(NpcDialogue.Actor actor, NpcPlaces.Place place) {
        Record record = record(actor);
        if (place == null || place.id.equals(record.placeId)) return;
        record.placeId = place.id;
        write.accept(actor.name(), encode(record));
    }

    synchronized void adjustFamiliarity(NpcDialogue.Actor actor, int change) {
        Record record = record(actor);
        int adjusted = clampFamiliarity(record.familiarity + change);
        if (adjusted == record.familiarity) return;
        record.familiarity = adjusted;
        write.accept(actor.name(), encode(record));
    }

    private static int clampFamiliarity(int value) {
        return Math.max(0, Math.min(MAX_FAMILIARITY, value));
    }

    private Record record(NpcDialogue.Actor actor) {
        Record record = saved.get(actor);
        if (record == null) {
            record = decode(read.apply(actor.name()));
            saved.put(actor, record);
        }
        return record;
    }

    private static String cleanNote(String text) {
        String note = NpcAgent.clean(text);
        return note.length() <= MAX_NOTE_LENGTH ? note : "";
    }

    private static <T> void append(ArrayDeque<T> items, T item, int limit) {
        if (items.size() == limit) items.removeFirst();
        items.addLast(item);
    }

    private static Record decode(String text) {
        Record record = new Record();
        if (text == null || text.isEmpty() || text.length() > MAX_RECORD_LENGTH) return record;
        try {
            JSONObject object = new JSONObject(text);
            record.familiarity = clampFamiliarity(object.optInt("familiarity", 0));
            String placeId = NpcAgent.clean(object.optString("place_id", ""));
            if (placeId.length() <= 160) record.placeId = placeId;
            JSONArray turns = object.optJSONArray("turns");
            if (turns != null) {
                for (int i = Math.max(0, turns.length() - MAX_TURNS); i < turns.length(); i++) {
                    JSONObject turn = turns.optJSONObject(i);
                    if (turn == null) continue;
                    String player = NpcAgent.clean(turn.optString("denis"));
                    String line = NpcAgent.clean(turn.optString("resident"));
                    if (!player.isEmpty() && !line.isEmpty()) record.turns.addLast(new NpcAgent.Exchange(player, line));
                }
            }
            JSONArray notes = object.optJSONArray("notes");
            if (notes != null) {
                for (int i = Math.max(0, notes.length() - MAX_NOTES); i < notes.length(); i++) {
                    String note = cleanNote(notes.optString(i));
                    if (!note.isEmpty() && !record.notes.contains(note)) record.notes.addLast(note);
                }
            }
        } catch (JSONException malformed) {
            return new Record();
        }
        return record;
    }

    private static String encode(Record record) {
        try {
            JSONArray turns = new JSONArray();
            for (NpcAgent.Exchange turn : record.turns) {
                turns.put(new JSONObject().put("denis", turn.player).put("resident", turn.resident));
            }
            return new JSONObject().put("turns", turns).put("notes", new JSONArray(record.notes))
                    .put("familiarity", record.familiarity).put("place_id", record.placeId).toString();
        } catch (JSONException invalid) {
            throw new IllegalStateException(invalid);
        }
    }
}
