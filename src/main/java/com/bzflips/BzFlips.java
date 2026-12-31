package com.bzflips;

import com.google.gson.GsonBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class BzFlips implements ClientModInitializer {
    private static final Logger LOG = LoggerFactory.getLogger("bzflips");
    private static final String API = "https://api.hypixel.net/v2/";
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    private Config config = new Config();
    private volatile Map<String, String> names = Map.of();
    private volatile List<Flips.Flip> flips = List.of();
    private volatile long updatedAt;
    private volatile String status = "Loading...";
    private volatile boolean visible = false;
    private ScheduledExecutorService pool;

    @Override
    public void onInitializeClient() {
        loadConfig();
        if (config.corpseEsp) Corpses.init();
        pool = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "bzflips-fetch");
            t.setDaemon(true);
            return t;
        });
        pool.scheduleWithFixedDelay(this::refresh, 0, 20, TimeUnit.SECONDS);

        // Buttons appear beside the inventory and chest menus, including the Bazaar.
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (screen instanceof AbstractContainerScreen<?>) new Panel(mc, screen, width);
        });
    }

    /** The buttons for one open menu. The list only changes when you press Refresh. */
    private final class Panel {
        private final Button toggle;
        private final Button reload;
        private final Button[][] rows = new Button[Math.max(config.rows, 1)][3];
        private final Flips.Flip[] shown = new Flips.Flip[rows.length];
        private List<Flips.Flip> snapshot = List.of();

        Panel(Minecraft mc, Screen screen, int screenWidth) {
            // Fit in the space left of a standard 176 pixel wide menu.
            int w = Math.max(90, Math.min(210, (screenWidth - 176) / 2 - 8));
            var widgets = Screens.getWidgets(screen);

            toggle = Button.builder(Component.empty(), btn -> {
                visible = !visible;
                snapshot = List.of();
                if (visible) {
                    status = "Loading...";
                    say("Loading bazaar prices...");
                    pool.execute(() -> {
                        refresh();
                        say(status.isEmpty() ? "Loaded " + flips.size() + " flips" : status);
                    });
                } else {
                    say("Flip list hidden");
                }
                update();
            }).bounds(4, 4, w - 42, 16).build();
            reload = Button.builder(Component.literal("Refresh"), btn -> {
                say("Refreshing...");
                pool.execute(() -> {
                    BzFlips.this.refresh();
                    mc.execute(() -> {
                        snapshot = flips;
                        update();
                    });
                    say(status.isEmpty() ? "List refreshed" : status);
                });
            }).bounds(4 + w - 42, 4, 42, 16).build();
            widgets.add(toggle);
            widgets.add(reload);

            for (int i = 0; i < rows.length; i++) {
                int row = i;
                int y = 22 + i * 17;
                rows[i][0] = Button.builder(Component.empty(), btn -> {
                    // One click sends one command. You place the order yourself.
                    say("Opening /bz " + shown[row].name());
                    if (mc.player != null) mc.player.connection.sendCommand("bz " + shown[row].name());
                }).bounds(4, y, w - 36, 16).build();
                rows[i][1] = Button.builder(Component.literal("B"), btn -> copy(mc, shown[row], true))
                        .bounds(4 + w - 36, y, 18, 16).build();
                rows[i][2] = Button.builder(Component.literal("S"), btn -> copy(mc, shown[row], false))
                        .bounds(4 + w - 18, y, 18, 16).build();
                for (Button button : rows[i]) widgets.add(button);
            }

            update();
            ScreenEvents.afterTick(screen).register(sc -> {
                if (snapshot.isEmpty() && !flips.isEmpty()) snapshot = flips;
                update();
            });
        }

        private void update() {
            String title = !visible ? "Show flips" : status.isEmpty() ? "Hide flips" : status;
            toggle.setMessage(Component.literal(title));
            reload.visible = visible;
            for (int i = 0; i < rows.length; i++) {
                boolean show = visible && i < snapshot.size();
                for (Button button : rows[i]) button.visible = show;
                if (!show) continue;
                Flips.Flip f = snapshot.get(i);
                if (f.equals(shown[i])) continue;
                shown[i] = f;
                rows[i][0].setMessage(Component.literal(shorten(f.coinsPerHour()) + "/h " + f.name()));
                rows[i][0].setTooltip(Tooltip.create(Component.literal(f.name()
                        + "\nBuy order: " + shorten(f.buyAt()) + "\nSell offer: " + shorten(f.sellAt())
                        + String.format(Locale.ROOT, "\nProfit: %s (%.1f%%)", shorten(f.profit()), f.marginPct())
                        + "\nBought from players per hour: " + shorten(f.boughtPerHour())
                        + "\nSold to players per hour: " + shorten(f.soldPerHour())
                        + "\nEstimate: " + shorten(f.units()) + " items = " + shorten(f.coinsPerHour()) + " coins/h"
                        + "\nClick to open in Bazaar")));
                rows[i][1].setTooltip(Tooltip.create(Component.literal("Copy buy order price")));
                rows[i][2].setTooltip(Tooltip.create(Component.literal("Copy sell offer price")));
            }
        }
    }

    private static void say(String text) {
        LOG.info(text);
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player != null) mc.player.sendSystemMessage(Component.literal("[BZ Flips] " + text));
        });
    }

    private void refresh() {
        if (!visible) return; // don't hit the API while the list is hidden
        try {
            if (names.isEmpty()) names = Flips.parseNames(get("resources/skyblock/items"));
            flips = Flips.find(get("skyblock/bazaar"), names, config);
            updatedAt = System.currentTimeMillis();
            status = flips.isEmpty() ? "No flips match your filters" : "";
        } catch (Throwable e) {
            LOG.error("Bazaar update failed", e);
            status = "Update failed: " + e;
        }
    }

    private String get(String path) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(API + path)).timeout(Duration.ofSeconds(15)).build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) throw new IllegalStateException("HTTP " + response.statusCode());
        return response.body();
    }

    private void copy(Minecraft mc, Flips.Flip f, boolean buy) {
        if (mc.player == null) return;
        String price = String.format(Locale.ROOT, "%.1f", buy ? f.buyAt() : f.sellAt());
        mc.keyboardHandler.setClipboard(price);
        say("Copied " + price + " for " + f.name());
    }

    private static String shorten(double v) {
        if (v >= 1_000_000) return String.format(Locale.ROOT, "%.2fM", v / 1_000_000);
        if (v >= 1_000) return String.format(Locale.ROOT, "%.1fk", v / 1_000);
        return String.format(Locale.ROOT, "%.1f", v);
    }

    private void loadConfig() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("bzflips.json");
        var gson = new GsonBuilder().setPrettyPrinting().create();
        try {
            if (Files.exists(file)) {
                Config loaded = gson.fromJson(Files.readString(file), Config.class);
                if (loaded != null) config = loaded;
            } else {
                Files.writeString(file, gson.toJson(config));
            }
        } catch (Exception e) {
            status = "Bad config file, using defaults";
        }
    }
}
