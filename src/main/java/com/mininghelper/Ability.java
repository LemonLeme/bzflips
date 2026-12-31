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
    private static long lastTitle;

    static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(Ability::read);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay) return;
            Matcher m = READY.matcher(ChatFormatting.stripFormatting(message.getString()));
            if (m.find()) title(m.group(1));
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("mininghelper", "ability"), (g, delta) -> {
            Minecraft mc = Minecraft.getInstance();
            if (name == null || mc.gui.hud.isHidden()) return;
            boolean ready = time.equals("Available");
            String text = name + ": " + (ready ? "Ready" : time);
            // Sit below the potion effect icons when there are any.
            int y = mc.player != null && !mc.player.getActiveEffects().isEmpty() ? 54 : 4;
            g.text(mc.font, text, g.guiWidth() - mc.font.width(text) - 4, y, ready ? 0xFF55FF55 : 0xFFFFFF55, true);
        });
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
        name = newName;
        time = newTime;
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
