package com.bzflips;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/** Finds frozen corpses (armor stands wearing a known helmet) and marks them through walls. */
final class Corpses {
    private enum Type {
        LAPIS("Lapis", "LAPIS_ARMOR_HELMET", 0xFF5555FF),
        UMBER("Umber", "ARMOR_OF_YOG_HELMET", 0xFFFFAA00),
        TUNGSTEN("Tungsten", "MINERAL_HELMET", 0xFFCCCCCC),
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
    private static Object level;
    private static int ticks;
    private static int announced;

    static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(Corpses::scan);
        LevelRenderEvents.BEFORE_GIZMOS.register(context -> draw());
    }

    private static void scan(Minecraft mc) {
        if (mc.level != level) { // new world or a new shaft
            level = mc.level;
            found.clear();
            announced = 0;
            ticks = 0;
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
                if (type.helmet.equals(id)) found.putIfAbsent(stand.blockPosition(), type);
            }
        }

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

    private static void draw() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level != level || mc.gui.hud.isHidden()) return;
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
