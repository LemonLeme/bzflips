package com.mininghelper;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pickaxe ability cooldown in the top right, and a title when it's ready again. */
final class Ability {
    private static final String NAMES = "(Mining Speed Boost|Pickobulus|Maniac Miner|Gemstone Infusion"
            + "|Sheer Force|Anomalous Desire|Vein Seeker|Tunnel Vision|Hazardous Miner)";
    // Tab list, under "Pickaxe Ability:", for example " Pickobulus: 34s" or " Pickobulus: Available".
    private static final Pattern TAB = Pattern.compile("\\s*" + NAMES + ": (.+?)\\s*");
    private static final Pattern READY = Pattern.compile("^\\s*" + NAMES + " is now available!");

    private static String name;
    private static String time;
    private static int ticks;
    // The server only refreshes the tab list every few seconds, so count down here in between.
    private static final Pattern DURATION = Pattern.compile("(?:(\\d+)m ?)?(\\d+)s");
    private static long readyAt;
    private static boolean shown; // the server said it's ready before the tab list caught up
    private static boolean used;  // you used it, but the tab list still says it's ready
    private static final Pattern USED = Pattern.compile("^\\s*You used your " + NAMES + " Pickaxe Ability!");
    private static long lastTitle;

    static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(Ability::read);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay) return;
            if (USED.matcher(ChatFormatting.stripFormatting(message.getString())).find()) {
                Pickobulus.onThrow();
                used = true;
                shown = false;
            }
            Matcher m = READY.matcher(ChatFormatting.stripFormatting(message.getString()));
            if (m.find()) {
                if (m.group(1).equals(name)) readyAt = 0;
                if (m.group(1).equals(name)) shown = true;
                used = false;
                title(m.group(1));
            }
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("mininghelper", "ability"), (g, delta) -> {
            Minecraft mc = Minecraft.getInstance();
            if (name == null || mc.gui.hud.isHidden()) return;
            boolean ready = isReady();
            String text = name + ": " + (ready ? "Ready" : used && time.equals("Available") ? "Used" : remaining());
            // Sit below the potion effect icons when there are any.
            int y = mc.player != null && !mc.player.getActiveEffects().isEmpty() ? 54 : 4;
            int x = g.guiWidth() - mc.font.width(text) - 4;
            g.text(mc.font, text, x, y, ready ? 0xFF55FF55 : 0xFFFFFF55, true);
            if (pickobulusReady() && Pickobulus.holdingDrill()) {
                String preview = Pickobulus.summary();
                g.text(mc.font, preview, x - mc.font.width(preview) - 10, y, 0xFFFFFFFF, true);
            }
        });
    }

    private static boolean isReady() {
        return name != null && !used && (shown || time.equals("Available"));
    }

    static boolean pickobulusReady() {
        return "Pickobulus".equals(name) && isReady();
    }

    private static void read(Minecraft mc) {
        if (++ticks % 5 != 0) return;
        String newName = null;
        String newTime = null;
        if (mc.player != null) {
            for (PlayerInfo info : mc.player.connection.getListedOnlinePlayers()) {
                if (info.getTabListDisplayName() == null) continue;
                Matcher m = TAB.matcher(ChatFormatting.stripFormatting(info.getTabListDisplayName().getString()));
                if (m.matches()) {
                    newName = m.group(1);
                    newTime = m.group(2);
                }
            }
        }
        // Backup in case the server sends no "is now available" message.
        if (newName != null && newName.equals(name) && newTime.equals("Available") && !time.equals("Available")) {
            title(newName);
        }
        // Only resync when the server's number actually changes.
        if (newName == null || !newName.equals(name) || !newTime.equals(time)) {
            shown = false;
            used = false;
            readyAt = 0;
            if (newTime != null) {
                Matcher d = DURATION.matcher(newTime);
                if (d.matches()) {
                    int minutes = d.group(1) == null ? 0 : Integer.parseInt(d.group(1));
                    int seconds = minutes * 60 + Integer.parseInt(d.group(2));
                    readyAt = System.currentTimeMillis() + seconds * 1000L;
                }
            }
        }
        name = newName;
        time = newTime;
    }

    private static String remaining() {
        if (readyAt == 0) return time; // unrecognised format: show the server's text
        // Holds at 1s until the server confirms it's ready.
        long seconds = Math.max(1, (readyAt - System.currentTimeMillis() + 999) / 1000);
        return seconds + "s";
    }

    private static void title(String ability) {
        if (System.currentTimeMillis() - lastTitle < 5000) return; // chat and tab both report it
        lastTitle = System.currentTimeMillis();
        Minecraft mc = Minecraft.getInstance();
        mc.gui.hud.setTimes(5, 40, 10);
        mc.gui.hud.setSubtitle(Component.empty());
        mc.gui.hud.setTitle(Component.literal(ability).withColor(0xFFFF55));
    }
}
