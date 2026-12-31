package com.mininghelper;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.ChatFormatting;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Previews which ores Pickobulus would break, and estimates the mineshaft pity from them. */
final class Pickobulus {
    private static final Pattern DESTROYED = Pattern.compile("^\\s*Your Pickobulus destroyed ([\\d,]+) blocks!");
    private static double radius = 3.5;       // blast radius around the block you aim at
    private static int thrown = -1;           // preview count at the moment of the last throw
    private static final Pattern DRILL = Pattern.compile("\\bDRILL\\b");
    private static final double RANGE = 20;   // how far the pickaxe can be thrown

    private static List<BlockPos> blocks = List.of();
    private static BlockPos aim;              // block the preview is centred on
    // Measurement: what was solid around the aim point when you threw.
    private static final Map<BlockPos, String> before = new HashMap<>();
    private static BlockPos thrownAt;
    private static String throwInfo;
    private static int recordIn = -1;
    private static double pity;

    static void init(Config config) {
        radius = config.pickobulusRadius;
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            Matcher m = DESTROYED.matcher(ChatFormatting.stripFormatting(message.getString()));
            Minecraft mc = Minecraft.getInstance();
            if (overlay || thrown < 0 || mc.player == null || !m.find()) return;
            String text = "[Mining Helper] Previewed " + thrown + " blocks, destroyed " + m.group(1);
            thrown = -1;
            recordIn = 10; // give the block changes half a second to arrive
            mc.execute(() -> mc.player.sendSystemMessage(Component.literal(text)));
        });
        ClientTickEvents.END_CLIENT_TICK.register(Pickobulus::update);
        LevelRenderEvents.BEFORE_GIZMOS.register(context -> {
            if (Minecraft.getInstance().gui.hud.isHidden()) return;
            for (BlockPos pos : blocks) {
                // Not "always on top", so blocks in front hide the outline.
                Gizmos.cuboid(new AABB(pos).inflate(0.005), GizmoStyle.stroke(0xFFFFFF55));
            }
        });
    }

    /** Text for the HUD, shown only while the ability is ready. */
    static String summary() {
        String amount = pity == Math.floor(pity) ? String.valueOf((long) pity) : String.valueOf(pity);
        return blocks.size() + " blocks, +" + amount + " pity";
    }

    /** Called when the ability is used, before the preview is cleared. */
    static void onThrow() {
        thrown = blocks.isEmpty() ? -1 : blocks.size();
        Minecraft mc = Minecraft.getInstance();
        before.clear();
        recordIn = -1;
        if (thrown < 0 || aim == null || mc.player == null || mc.level == null) return;
        thrownAt = aim;
        Vec3 eye = mc.player.getEyePosition().subtract(Vec3.atLowerCornerOf(aim));
        Vec3 look = mc.player.getViewVector(1);
        throwInfo = String.format(Locale.ROOT, "eye %.2f %.2f %.2f look %.3f %.3f %.3f",
                eye.x, eye.y, eye.z, look.x, look.y, look.z);
        for (BlockPos pos : BlockPos.betweenClosed(aim.offset(-10, -10, -10), aim.offset(10, 10, 10))) {
            var state = mc.level.getBlockState(pos);
            if (!state.isAir()) before.put(pos.immutable(), BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath());
        }
    }

    /** True only for drills: the last lore line reads like "LEGENDARY DRILL". */
    static boolean holdingDrill() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return false;
        var lines = mc.player.getMainHandItem().getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines();
        for (int i = lines.size() - 1; i >= 0; i--) {
            String line = ChatFormatting.stripFormatting(lines.get(i).getString()).trim();
            if (!line.isEmpty()) return DRILL.matcher(line).find();
        }
        return false;
    }

    /** Writes every block that changed, as offsets from the aim point. */
    private static void record(Minecraft mc) {
        StringBuilder out = new StringBuilder();
        int count = 0;
        for (var e : before.entrySet()) {
            String now = BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(e.getKey()).getBlock()).getPath();
            if (now.equals(e.getValue())) continue;
            BlockPos d = e.getKey().subtract(thrownAt);
            out.append(d.getX()).append(' ').append(d.getY()).append(' ').append(d.getZ())
                    .append(' ').append(e.getValue()).append(" -> ").append(now).append('\n');
            count++;
        }
        before.clear();
        try {
            Path file = FabricLoader.getInstance().getConfigDir().resolve("mininghelper-pickobulus.txt");
            Files.writeString(file, "throw " + throwInfo + " changed " + count + "\n" + out,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            mc.player.sendSystemMessage(Component.literal(
                    "[Mining Helper] Recorded " + count + " changed blocks to config/mininghelper-pickobulus.txt"));
        } catch (IOException e) {
            mc.player.sendSystemMessage(Component.literal("[Mining Helper] Could not save the throw: " + e));
        }
    }

    private static void update(Minecraft mc) {
        if (recordIn > 0 && --recordIn == 0 && mc.level != null && mc.player != null) record(mc);
        blocks = List.of();
        pity = 0;
        if (mc.player == null || mc.level == null || !Ability.pickobulusReady() || !holdingDrill()) return;

        Vec3 eye = mc.player.getEyePosition();
        Vec3 end = eye.add(mc.player.getViewVector(1).scale(RANGE));
        BlockHitResult hit = mc.level.clip(
                new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() != HitResult.Type.BLOCK) return;

        aim = hit.getBlockPos();
        List<BlockPos> result = new ArrayList<>();
        double total = 0;
        boolean inShaft = Corpses.inMineshaft();
        int reach = (int) Math.min(radius, 8);
        for (BlockPos pos : BlockPos.betweenClosed(hit.getBlockPos().offset(-reach, -reach, -reach),
                hit.getBlockPos().offset(reach, reach, reach))) {
            if (pos.distSqr(hit.getBlockPos()) > radius * radius) continue;
            int points = points(BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(pos).getBlock()).getPath());
            if (points < 0) continue;
            result.add(pos.immutable());
            // Blocks broken by an ability count as "spread" blocks, worth half.
            if (!inShaft) total += points / 2.0;
        }
        blocks = result;
        pity = total;
    }

    /** Pity value of a block, 0 for ores that give none, -1 for blocks Pickobulus leaves alone. */
    private static int points(String id) {
        switch (id) {
            case "gray_wool", "cyan_terracotta", "prismarine", "prismarine_bricks", "dark_prismarine",
                 "light_blue_wool": return 2;                        // mithril
            case "polished_diorite": return 8;                       // titanium
            case "packed_ice": return 4;                             // glacite
            case "clay", "infested_cobblestone", "cobblestone", "cobblestone_slab",
                 "cobblestone_stairs": return 4;                     // tungsten
            case "terracotta", "brown_terracotta", "smooth_red_sandstone": return 4; // umber
            default:
        }
        if (id.endsWith("_stained_glass") || id.endsWith("_stained_glass_pane")) {
            boolean highTier = id.startsWith("blue_") || id.startsWith("brown_")
                    || id.startsWith("green_") || id.startsWith("black_");
            return highTier ? 10 : 8;                                // gemstones
        }
        return id.endsWith("_ore") ? 0 : -1;
    }
}
