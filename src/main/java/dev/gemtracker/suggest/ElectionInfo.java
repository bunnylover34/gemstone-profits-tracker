package dev.gemtracker.suggest;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Current mayor, minister and the running election, from Hypixel's public (keyless) election endpoint. */
public record ElectionInfo(Politician mayor, Politician minister, int electionYear, List<Candidate> candidates) {

    public record Perk(String name, String description) {
    }

    public record Politician(String name, List<Perk> perks) {
    }

    public record Candidate(String name, long votes, List<Perk> perks) {
    }

    /** Perks that change mining supply or the cost of refining (more supply ⇒ lower prices). */
    private static final String[] MINING_WORDS = {"mining", "fiesta", "forge", "prospection", "mineshaft", "glacite", "gemstone"};

    public static ElectionInfo parse(String body) {
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        if (root.has("success") && !root.get("success").getAsBoolean()) {
            throw new IllegalStateException("Election API returned success=false");
        }
        JsonObject mayorJson = root.getAsJsonObject("mayor");
        Politician mayor = new Politician(str(mayorJson, "name"), perks(mayorJson.getAsJsonArray("perks")));

        Politician minister = null;
        if (mayorJson.has("minister") && mayorJson.get("minister").isJsonObject()) {
            JsonObject m = mayorJson.getAsJsonObject("minister");
            List<Perk> perks = new ArrayList<>();
            if (m.has("perk") && m.get("perk").isJsonObject()) {
                JsonObject p = m.getAsJsonObject("perk");
                perks.add(new Perk(str(p, "name"), clean(str(p, "description"))));
            }
            minister = new Politician(str(m, "name"), perks);
        }

        int year = 0;
        List<Candidate> candidates = new ArrayList<>();
        if (root.has("current") && root.get("current").isJsonObject()) {
            JsonObject current = root.getAsJsonObject("current");
            year = current.has("year") ? current.get("year").getAsInt() : 0;
            JsonArray array = current.getAsJsonArray("candidates");
            if (array != null) {
                for (JsonElement e : array) {
                    JsonObject c = e.getAsJsonObject();
                    long votes = c.has("votes") ? c.get("votes").getAsLong() : 0;
                    candidates.add(new Candidate(str(c, "name"), votes, perks(c.getAsJsonArray("perks"))));
                }
            }
            candidates.sort(Comparator.comparingLong(Candidate::votes).reversed());
        }
        return new ElectionInfo(mayor, minister, year, candidates);
    }

    public Candidate leader() {
        return candidates.isEmpty() ? null : candidates.getFirst();
    }

    public long totalVotes() {
        return candidates.stream().mapToLong(Candidate::votes).sum();
    }

    /** Names of active mayor/minister perks that touch mining. */
    public List<String> activeMiningPerks() {
        List<String> out = new ArrayList<>();
        addMining(out, mayor);
        addMining(out, minister);
        return out;
    }

    public static List<String> miningPerks(List<Perk> perks) {
        List<String> out = new ArrayList<>();
        for (Perk p : perks) {
            String text = (p.name() + " " + p.description()).toLowerCase(Locale.ROOT);
            for (String w : MINING_WORDS) {
                if (text.contains(w)) {
                    out.add(p.name());
                    break;
                }
            }
        }
        return out;
    }

    private static void addMining(List<String> out, Politician p) {
        if (p != null) out.addAll(miningPerks(p.perks()));
    }

    private static List<Perk> perks(JsonArray array) {
        List<Perk> out = new ArrayList<>();
        if (array == null) return out;
        for (JsonElement e : array) {
            JsonObject p = e.getAsJsonObject();
            out.add(new Perk(str(p, "name"), clean(str(p, "description"))));
        }
        return out;
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        return e == null || e.isJsonNull() ? "" : e.getAsString();
    }

    /** Strips Minecraft § colour codes. */
    static String clean(String s) {
        return s.replaceAll("§.", "");
    }
}
