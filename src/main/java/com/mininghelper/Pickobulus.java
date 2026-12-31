package com.mininghelper;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Previews which ores Pickobulus would break, and estimates the mineshaft pity from them. */
final class Pickobulus {
    private static final int RADIUS = 3;      // blast radius around the block you aim at
    private static final double RANGE = 20;   // how far the pickaxe can be thrown

    private static List<BlockPos> blocks = List.of();
    private static double pity;

    static void init(Config config) {
        ClientTickEvents.END_CLIENT_TICK.register(Pickobulus::update);
        LevelRenderEvents.BEFORE_GIZMOS.register(context -> {
            if (Minecraft.getInstance().gui.hud.isHidden()) return;
            for (BlockPos pos : blocks) {
                var box = Gizmos.cuboid(new AABB(pos).inflate(0.002), GizmoStyle.stroke(0xFFFFFF55));
                if (config.corpseEsp) box.setAlwaysOnTop(); // same switch as other see-through drawing
            }
        });
    }

    /** Text for the HUD, shown only while the ability is ready. */
    static String summary() {
        String amount = pity == Math.floor(pity) ? String.valueOf((long) pity) : String.valueOf(pity);
        return blocks.size() + " blocks, +" + amount + " pity";
    }

    private static void update(Minecraft mc) {
        blocks = List.of();
        pity = 0;
        if (mc.player == null || mc.level == null || !Ability.pickobulusReady()) return;

        Vec3 eye = mc.player.getEyePosition();
        Vec3 end = eye.add(mc.player.getViewVector(1).scale(RANGE));
        BlockHitResult hit = mc.level.clip(
                new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() != HitResult.Type.BLOCK) return;

        List<BlockPos> result = new ArrayList<>();
        double total = 0;
        boolean inShaft = Corpses.inMineshaft();
        for (BlockPos pos : BlockPos.betweenClosed(hit.getBlockPos().offset(-RADIUS, -RADIUS, -RADIUS),
                hit.getBlockPos().offset(RADIUS, RADIUS, RADIUS))) {
            if (pos.distSqr(hit.getBlockPos()) > RADIUS * RADIUS) continue;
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
