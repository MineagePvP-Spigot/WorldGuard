package com.sk89q.worldguard.bukkit.border;

import com.sk89q.worldguard.bukkit.lang.Messages;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** An immutable particle selection for the legacy 1.8.8 client packet. */
public final class BorderParticle {

    private static final int[] NO_DATA = new int[0];
    private static final LegacyPackets PACKETS = LegacyPackets.load();
    public static final BorderParticle REDSTONE = new BorderParticle("REDSTONE", NO_DATA);

    private final String name;
    private final int[] data;

    private BorderParticle(String name, int[] data) {
        this.name = name;
        this.data = data;
    }

    public static boolean isSupported() {
        return PACKETS != null;
    }

    public static BorderParticle parse(String particleName, String materialName, int materialData) {
        String name = particleName == null ? "" : particleName.trim().toUpperCase(Locale.ROOT)
                .replace('-', '_').replace(' ', '_');
        if (name.isEmpty() || (PACKETS != null && !PACKETS.particles.containsKey(name))) {
            throw new IllegalArgumentException(Messages.text("console.region-border.unknown-particle",
                    "Unknown 1.8.8 particle '%1%'.", particleName));
        }
        if ("REDSTONE".equals(name)) {
            return REDSTONE;
        }

        boolean item = "ITEM_CRACK".equals(name);
        boolean block = "BLOCK_CRACK".equals(name) || "BLOCK_DUST".equals(name);
        if (!item && !block) {
            return new BorderParticle(name, NO_DATA);
        }

        Material material = materialName == null ? null : Material.matchMaterial(materialName.trim());
        if (material == null || material == Material.AIR || (block && !material.isBlock())
                || (item && PACKETS != null && !PACKETS.hasItem(material.getId()))) {
            throw new IllegalArgumentException(Messages.text("console.region-border.invalid-material",
                    "Invalid particle material '%1%' for %2%.", materialName, name));
        }
        int maximumData = item ? Short.MAX_VALUE : 15;
        if (materialData < 0 || materialData > maximumData) {
            throw new IllegalArgumentException(Messages.text("console.region-border.invalid-material-data",
                    "Particle material data for %1% must be between 0 and %2%.", name, maximumData));
        }

        if (item) {
            return new BorderParticle(name, new int[] { material.getId(), materialData });
        }

        // The 1.8 client unpacks a block state from one integer.
        int blockState = material.getId() | (materialData << 12);
        if (PACKETS != null && !PACKETS.hasBlockState(blockState)) {
            throw new IllegalArgumentException(Messages.text("console.region-border.invalid-block-state",
                    "Particle material %1% does not have block data %2%.", materialName, materialData));
        }
        return new BorderParticle(name, new int[] { blockState });
    }

    Object getConnection(Player player) {
        if (PACKETS == null || !PACKETS.playerClass.isInstance(player)) {
            return null;
        }
        try {
            return PACKETS.connection.get(PACKETS.handle.invoke(player));
        } catch (ReflectiveOperationException ex) {
            throw sendFailure(ex);
        }
    }

    void send(Object connection, double x, double y, double z) {
        // For a single colored dust particle, 1.8 encodes RGB in the offsets with speed 1 and count 0.
        // A nonzero red component gives deterministic red.
        boolean redstone = "REDSTONE".equals(name);
        try {
            Object packet = PACKETS.packet.newInstance(PACKETS.particles.get(name), false,
                    (float) x, (float) y, (float) z, redstone ? 1F : 0F, 0F, 0F,
                    redstone ? 1F : 0F, redstone ? 0 : 1, data);
            PACKETS.sendPacket.invoke(connection, packet);
        } catch (ReflectiveOperationException ex) {
            throw sendFailure(ex);
        }
    }

    private IllegalStateException sendFailure(ReflectiveOperationException cause) {
        return new IllegalStateException(Messages.text("console.region-border.particle-send-failed",
                "Could not send the %1% region border particle.", name), cause);
    }

    /** Resolves the supported CraftBukkit implementation once without requiring it at compile time. */
    private static final class LegacyPackets {

        private final Map<String, Object> particles = new HashMap<String, Object>();
        private final Class<?> playerClass;
        private final Method handle;
        private final Field connection;
        private final Constructor<?> packet;
        private final Method sendPacket;
        private final Method itemById;
        private final Method blockByCombinedId;
        private final Method blockCombinedId;

        private static LegacyPackets load() {
            try {
                return new LegacyPackets();
            } catch (ReflectiveOperationException | LinkageError | SecurityException ex) {
                return null;
            }
        }

        private LegacyPackets() throws ReflectiveOperationException {
            String nms = "net.minecraft.server.v1_8_R3.";
            Class<?> particleClass = Class.forName(nms + "EnumParticle");
            for (Object particle : particleClass.getEnumConstants()) {
                particles.put(((Enum<?>) particle).name(), particle);
            }
            Class<?> packetClass = Class.forName(nms + "Packet");
            playerClass = Class.forName("org.bukkit.craftbukkit.v1_8_R3.entity.CraftPlayer",
                    false, BorderParticle.class.getClassLoader());
            handle = playerClass.getMethod("getHandle");
            connection = handle.getReturnType().getField("playerConnection");
            packet = Class.forName(nms + "PacketPlayOutWorldParticles").getConstructor(
                    particleClass, boolean.class, float.class, float.class, float.class, float.class,
                    float.class, float.class, float.class, int.class, int[].class);
            sendPacket = connection.getType().getMethod("sendPacket", packetClass);
            itemById = Class.forName(nms + "Item", false, BorderParticle.class.getClassLoader())
                    .getMethod("getById", int.class);
            Class<?> blockClass = Class.forName(nms + "Block", false, BorderParticle.class.getClassLoader());
            blockByCombinedId = blockClass.getMethod("getByCombinedId", int.class);
            blockCombinedId = blockClass.getMethod("getCombinedId", blockByCombinedId.getReturnType());
        }

        private boolean hasItem(int materialId) {
            try {
                return itemById.invoke(null, materialId) != null;
            } catch (ReflectiveOperationException ex) {
                throw new IllegalArgumentException(Messages.text("console.region-border.item-lookup-failed",
                        "Could not check region border particle item ID %1%.", materialId), ex);
            }
        }

        private boolean hasBlockState(int id) {
            try {
                Object state = blockByCombinedId.invoke(null, id);
                return state != null && ((Integer) blockCombinedId.invoke(null, state)).intValue() == id;
            } catch (ReflectiveOperationException ex) {
                // Invalid legacy data may throw while the server decodes the state.
                return false;
            }
        }
    }
}
