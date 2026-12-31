package com.mininghelper;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.ScoreHolder;
import net.minecraft.world.scores.Scoreboard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds frozen corpses (armor stands wearing a known helmet) and marks them through walls. */
final class Corpses {
    private enum Type {
        LAPIS("Lapis", "LAPIS_ARMOR_HELMET", 0xFF5555FF),
        UMBER("Umber", "ARMOR_OF_YOG_HELMET", 0xFFFFAA00),
        TUNGSTEN("Tungsten", "MINERAL_HELMET", 0xFFAAAAAA),
        VANGUARD("Vanguard", "VANGUARD_HELMET", 0xFF55FFFF);

        final String label;
        final String helmet;
        final int color;

        Type(String label, String helmet, int color) {
            this.label = label;
            this.helmet = helmet;
            this.color = color;
        }
    }

    private static final Map<BlockPos, Type> found = new LinkedHashMap<>();
    private static final Set<BlockPos> looted = new HashSet<>();
    // Sent by the server when you open a corpse. Anchored so player chat can't trigger it.
    private static final Pattern LOOT = Pattern.compile("^\\s*(LAPIS|UMBER|TUNGSTEN|VANGUARD) CORPSE LOOT!");
    private static Object level;
    private static int ticks;
    private static int announced;
    private static Config config;
    private static boolean titleShown;
    private static int waited;
    private static final List<Entity> littlefoots = new ArrayList<>();
    private static final Set<Integer> alerted = new HashSet<>();
    private static int shaftTitleAt = -1000;

    // The sidebar shows a short code for the shaft, such as JASP1 or FAIRC.
    private static final Pattern SHAFT = Pattern.compile(
            "(TOPA|SAPP|AMET|AMBE|JADE|TITA|UMBE|TUNG|FAIR|RUBY|ONYX|AQUA|CITR|PERI|JASP|OPAL|LITT)_?([12CL])\\b");
    private static final Map<String, String> SHAFT_NAMES = Map.ofEntries(
            Map.entry("TOPA", "Topaz"), Map.entry("SAPP", "Sapphire"), Map.entry("AMET", "Amethyst"),
            Map.entry("AMBE", "Amber"), Map.entry("JADE", "Jade"), Map.entry("TITA", "Titanium"),
            Map.entry("UMBE", "Umber"), Map.entry("TUNG", "Tungsten"), Map.entry("FAIR", "Vanguard"),
            Map.entry("RUBY", "Ruby"), Map.entry("ONYX", "Onyx"), Map.entry("AQUA", "Aquamarine"),
            Map.entry("CITR", "Citrine"), Map.entry("PERI", "Peridot"), Map.entry("JASP", "Jasper"),
            Map.entry("OPAL", "Opal"), Map.entry("LITT", "Littlefoot's Den"));
    // Tab list lines look like " Lapis: NOT LOOTED", one per corpse.
    private static final Pattern TAB_CORPSE = Pattern.compile("\\s*(Lapis|Umber|Tungsten|Vanguard): (?:NOT )?LOOTED\\s*");

    static void init(Config loaded) {
        config = loaded;
        ClientTickEvents.END_CLIENT_TICK.register(Corpses::scan);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay) onMessage(ChatFormatting.stripFormatting(message.getString()));
        });
        if (config.corpseEsp) LevelRenderEvents.BEFORE_GIZMOS.register(context -> draw());
    }

    private static void scan(Minecraft mc) {
        if (mc.level != level) { // new world or a new shaft
            level = mc.level;
            found.clear();
            looted.clear();
            announced = 0;
            ticks = 0;
            titleShown = false;
            waited = 0;
            littlefoots.clear();
            alerted.clear();
            shaftTitleAt = -1000;
        }
        if (mc.level == null || mc.player == null || ++ticks % 10 != 0) return;

        int before = found.size();
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof ArmorStand stand)) continue;
            if (stand.hasCustomName() || stand.isInvisible() || stand.showBasePlate()) continue;
            String id = stand.getItemBySlot(EquipmentSlot.HEAD)
                    .getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                    .copyTag().getStringOr("id", "");
            for (Type type : Type.values()) {
                if (type.helmet.equals(id) && !looted.contains(stand.blockPosition())) {
                    found.putIfAbsent(stand.blockPosition(), type);
                }
            }
        }

        if (config.mineshaftTitle && !titleShown) showTitle(mc);

        if (!config.corpseEsp) return;
        findLittlefoot(mc);
        // Announce once the list has stopped growing.
        if (found.size() == before && found.size() > announced) {
            announced = found.size();
            Map<String, Integer> counts = new TreeMap<>();
            for (Type type : found.values()) counts.merge(type.label, 1, Integer::sum);
            StringBuilder text = new StringBuilder("Corpses found:");
            counts.forEach((name, n) -> text.append(' ').append(n).append("x ").append(name));
            mc.player.sendSystemMessage(Component.literal(text.toString()));
        }
    }

    static boolean inMineshaft() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null && shaftType(mc) != null;
    }

    private static void showTitle(Minecraft mc) {
        String shaft = shaftType(mc);
        Map<String, Integer> counts = new TreeMap<>();
        for (PlayerInfo info : mc.player.connection.getListedOnlinePlayers()) {
            if (info.getTabListDisplayName() == null) continue;
            Matcher m = TAB_CORPSE.matcher(ChatFormatting.stripFormatting(info.getTabListDisplayName().getString()));
            if (m.matches()) counts.merge(m.group(1), 1, Integer::sum);
        }
        if (shaft == null && counts.isEmpty() && found.isEmpty()) return;

        // Give the sidebar and tab list up to 3 seconds to fill in (one step = half a second).
        waited++;
        if (waited < 6 && (shaft == null || counts.isEmpty())) return;
        if (waited < 2) return;

        // Fall back to the corpses seen in the world if the server has no tab list entry.
        if (counts.isEmpty()) for (Type type : found.values()) counts.merge(type.label, 1, Integer::sum);
        MutableComponent corpses = Component.empty();
        counts.forEach((name, n) -> {
            if (!corpses.getSiblings().isEmpty()) corpses.append(Component.literal(", ").withColor(0xFFFFFF));
            corpses.append(Component.literal(n + "x " + name).withColor(colorOf(name)));
        });

        titleShown = true;
        shaftTitleAt = ticks;
        mc.gui.hud.setTimes(10, 80, 20);
        mc.gui.hud.setSubtitle(counts.isEmpty() ? Component.literal("No corpses found") : corpses);
        mc.gui.hud.setTitle(Component.literal(shaft == null ? "Mineshaft" : shaft + " Mineshaft")
                .withStyle(ChatFormatting.AQUA));
    }

    /** Removes the outline of the closest corpse of the type you just opened. */
    private static void onMessage(String text) {
        Minecraft mc = Minecraft.getInstance();
        Matcher m = LOOT.matcher(text);
        if (mc.player == null || !m.find()) return;
        Type opened = Type.valueOf(m.group(1));
        BlockPos here = mc.player.blockPosition();
        found.entrySet().stream()
                .filter(e -> e.getValue() == opened && e.getKey().distSqr(here) < 100) // within 10 blocks
                .map(Map.Entry::getKey)
                .min(Comparator.comparingDouble(pos -> pos.distSqr(here)))
                .ifPresent(pos -> {
                    found.remove(pos);
                    looted.add(pos);
                });
    }

    private static int colorOf(String label) {
        for (Type type : Type.values()) {
            if (type.label.equals(label)) return type.color & 0xFFFFFF;
        }
        return 0xFFFFFF;
    }

    /** Littlefoot is recognised by its name tag. */
    private static void findLittlefoot(Minecraft mc) {
        littlefoots.clear();
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity.getCustomName() == null) continue;
            String name = ChatFormatting.stripFormatting(entity.getCustomName().getString());
            if (!name.contains("Littlefoot") || name.contains("Den")) continue;
            Entity mob = mobFor(mc, entity);
            if (!littlefoots.contains(mob)) littlefoots.add(mob);
        }

        // Let the mineshaft title finish first, so the two don't overwrite each other.
        if (ticks - shaftTitleAt < 110) return;
        boolean isNew = false;
        for (Entity mob : littlefoots) isNew |= alerted.add(mob.getId());
        if (isNew) {
            mc.gui.hud.setTimes(5, 50, 10);
            mc.gui.hud.setSubtitle(Component.empty());
            mc.gui.hud.setTitle(Component.literal("Littlefoot").withColor(0xFF55FF));
        }
    }

    /** The name tag is a separate armor stand, so look for the mob standing under it. */
    private static Entity mobFor(Minecraft mc, Entity tag) {
        if (!(tag instanceof ArmorStand)) return tag;
        AABB under = new AABB(tag.getX() - 1, tag.getY() - 4, tag.getZ() - 1,
                tag.getX() + 1, tag.getY() + 0.5, tag.getZ() + 1);
        return mc.level.getEntities(tag, under).stream()
                .filter(e -> e instanceof LivingEntity && !(e instanceof ArmorStand) && e != mc.player)
                .min(Comparator.comparingDouble(e -> e.distanceToSqr(tag)))
                .orElse(tag);
    }

    private static void drawLittlefoot() {
        int color = 0xFFFF55FF;
        for (Entity mob : littlefoots) {
            if (mob.isRemoved()) continue;
            Vec3 at = mob.position();
            // If only the name tag was found, assume a player-sized mob below it.
            AABB box = mob instanceof ArmorStand
                    ? new AABB(at.x - 0.3, at.y - 1.8, at.z - 0.3, at.x + 0.3, at.y, at.z + 0.3)
                    : mob.getBoundingBox();
            Gizmos.cuboid(box, GizmoStyle.stroke(color)).setAlwaysOnTop();
            Gizmos.billboardText("Littlefoot", new Vec3(at.x, box.maxY + 0.6, at.z),
                    TextGizmo.Style.forColorAndCentered(color)).setAlwaysOnTop();
        }
    }

    private static String shaftType(Minecraft mc) {
        Scoreboard scoreboard = mc.level.getScoreboard();
        Objective sidebar = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
        if (sidebar == null) return null;
        for (ScoreHolder holder : scoreboard.getTrackedPlayers()) {
            if (!scoreboard.listPlayerScores(holder).containsKey(sidebar)) continue;
            PlayerTeam team = scoreboard.getPlayersTeam(holder.getScoreboardName());
            if (team == null) continue;
            String line = ChatFormatting.stripFormatting(
                    team.getPlayerPrefix().getString() + team.getPlayerSuffix().getString());
            Matcher m = SHAFT.matcher(line);
            if (m.find()) {
                String variant = m.group(2).equals("C") ? " Crystal" : m.group(2).equals("2") ? " 2" : "";
                return SHAFT_NAMES.get(m.group(1)) + variant;
            }
        }
        return null;
    }

    private static void draw() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level != level || mc.gui.hud.isHidden()) return;
        drawLittlefoot();
        found.forEach((pos, type) -> {
            AABB box = new AABB(pos.getX(), pos.getY(), pos.getZ(), pos.getX() + 1, pos.getY() + 2, pos.getZ() + 1);
            Gizmos.cuboid(box, GizmoStyle.stroke(type.color)).setAlwaysOnTop();
            long metres = Math.round(Math.sqrt(mc.player.blockPosition().distSqr(pos)));
            Gizmos.billboardText(type.label + " " + metres + "m",
                    new Vec3(pos.getX() + 0.5, pos.getY() + 2.5, pos.getZ() + 0.5),
                    TextGizmo.Style.forColorAndCentered(type.color)).setAlwaysOnTop();
        });
    }
}
