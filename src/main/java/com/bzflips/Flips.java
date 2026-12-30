package com.bzflips;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Flip maths. No Minecraft code here, so it can be tested on its own. */
public final class Flips {
    public record Flip(String id, String name, double buyAt, double sellAt,
                       double profit, double marginPct, double coinsPerHour) {}

    public static Map<String, String> parseNames(String json) {
        Map<String, String> names = new HashMap<>();
        for (var e : JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("items")) {
            JsonObject item = e.getAsJsonObject();
            names.put(item.get("id").getAsString(),
                    item.get("name").getAsString().replaceAll("§.", ""));
        }
        return names;
    }

    public static List<Flip> find(String json, Map<String, String> names, Config c) {
        List<Flip> out = new ArrayList<>();
        JsonObject products = JsonParser.parseString(json).getAsJsonObject().getAsJsonObject("products");
        for (var entry : products.entrySet()) {
            JsonObject p = entry.getValue().getAsJsonObject();
            // Hypixel's naming: sell_summary = open BUY orders, buy_summary = open SELL offers.
            JsonArray buyOrders = p.getAsJsonArray("sell_summary");
            JsonArray sellOffers = p.getAsJsonArray("buy_summary");
            if (buyOrders.isEmpty() || sellOffers.isEmpty()) continue;

            double buyAt = buyOrders.get(0).getAsJsonObject().get("pricePerUnit").getAsDouble() + 0.1;
            double sellAt = sellOffers.get(0).getAsJsonObject().get("pricePerUnit").getAsDouble() - 0.1;
            double profit = sellAt * (1 - c.taxPercent / 100) - buyAt;
            double margin = profit / buyAt * 100;

            JsonObject q = p.getAsJsonObject("quick_status");
            double weekly = Math.min(q.get("buyMovingWeek").getAsDouble(), q.get("sellMovingWeek").getAsDouble());

            if (profit <= 0 || weekly < c.minWeeklyVolume || buyAt > c.maxBuyPrice
                    || margin > c.maxMarginPercent) continue;

            String id = entry.getKey();
            out.add(new Flip(id, names.getOrDefault(id, prettyName(id)), buyAt, sellAt,
                    profit, margin, profit * weekly / 168));
        }
        out.sort(Comparator.comparingDouble(Flip::coinsPerHour).reversed());
        return List.copyOf(out.subList(0, Math.min(Math.max(c.rows, 1), out.size())));
    }

    /** For bazaar products missing from the item list (enchants, essences, shards). */
    static String prettyName(String id) {
        String[] parts = id.split("_");
        String prefix = parts[0];
        boolean moved = parts.length > 1 && (prefix.equals("ENCHANTMENT") || prefix.equals("ESSENCE") || prefix.equals("SHARD"));
        StringBuilder s = new StringBuilder();
        for (int i = moved ? 1 : 0; i < parts.length; i++) {
            String w = parts[i];
            if (w.isEmpty()) continue;
            if (prefix.equals("ENCHANTMENT") && i == parts.length - 1 && w.matches("\\d+")) {
                s.append(roman(Integer.parseInt(w)));
            } else {
                s.append(w.charAt(0)).append(w.substring(1).toLowerCase(java.util.Locale.ROOT));
            }
            s.append(' ');
        }
        if (moved && prefix.equals("ESSENCE")) s.append("Essence");
        if (moved && prefix.equals("SHARD")) s.append("Shard");
        return s.toString().trim();
    }

    private static String roman(int n) {
        String[] r = {"0", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        return n >= 0 && n < r.length ? r[n] : String.valueOf(n);
    }
}
