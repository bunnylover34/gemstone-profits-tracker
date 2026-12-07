package dev.gemtracker.data;

import com.google.common.collect.ImmutableMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * The four tracked Crystal Hollows / Dwarven gemstones.
 *
 * <p>Skin textures are Hypixel SkyBlock's original skull textures for the Fine gemstone of each
 * type (as recorded in the NotEnoughUpdates item repo). Hypixel now serves gemstones as
 * resource-pack paper items, but the classic heads are still the recognisable icon set.
 */
public enum Gemstone {
    AMBER("Amber", ChatFormatting.GOLD, 0xFFFFAA00,
            "ewogICJ0aW1lc3RhbXAiIDogMTYxODA4Mzg0Njc1MCwKICAicHJvZmlsZUlkIiA6ICIyNzc1MmQ2ZTUyYmM0MzVjYmNhOWQ5NzY1MjQ2YWNhNSIsCiAgInByb2ZpbGVOYW1lIiA6ICJkZW1pbWVkIiwKICAic2lnbmF0dXJlUmVxdWlyZWQiIDogdHJ1ZSwKICAidGV4dHVyZXMiIDogewogICAgIlNLSU4iIDogewogICAgICAidXJsIiA6ICJodHRwOi8vdGV4dHVyZXMubWluZWNyYWZ0Lm5ldC90ZXh0dXJlLzRiMWNjZTIyZGUxOWVkNjcyN2FiYzVlNmMyZDU3ODY0Yzg3MWE0NGM5NTZiYmUyZWIzOTYwMjY5YjY4NmI4YjMiCiAgICB9CiAgfQp9"),
    SAPPHIRE("Sapphire", ChatFormatting.AQUA, 0xFF55FFFF,
            "ewogICJ0aW1lc3RhbXAiIDogMTYxODA4MzkwNDYxNSwKICAicHJvZmlsZUlkIiA6ICJmMjU5MTFiOTZkZDU0MjJhYTcwNzNiOTBmOGI4MTUyMyIsCiAgInByb2ZpbGVOYW1lIiA6ICJmYXJsb3VjaDEwMCIsCiAgInNpZ25hdHVyZVJlcXVpcmVkIiA6IHRydWUsCiAgInRleHR1cmVzIiA6IHsKICAgICJTS0lOIiA6IHsKICAgICAgInVybCIgOiAiaHR0cDovL3RleHR1cmVzLm1pbmVjcmFmdC5uZXQvdGV4dHVyZS8zNjE2MWRhYTM1ODllYzljODE4NzQ1OWFjMzZmZDRkZDI2NDZjMDQwNjc4ZDNiZmFjYjcyYTIyMTBjNmM4MDFjIgogICAgfQogIH0KfQ=="),
    JADE("Jade", ChatFormatting.GREEN, 0xFF55FF55,
            "ewogICJ0aW1lc3RhbXAiIDogMTYxODA4Mzg3NjAxNywKICAicHJvZmlsZUlkIiA6ICI0ZTMwZjUwZTdiYWU0M2YzYWZkMmE3NDUyY2ViZTI5YyIsCiAgInByb2ZpbGVOYW1lIiA6ICJfdG9tYXRvel8iLAogICJzaWduYXR1cmVSZXF1aXJlZCIgOiB0cnVlLAogICJ0ZXh0dXJlcyIgOiB7CiAgICAiU0tJTiIgOiB7CiAgICAgICJ1cmwiIDogImh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvYjI4ZjFjMGM1MDkyZTEyZDMzNzcwZGY0NWM1ODQ1YTk2MTA4ODYwMzliMzRhYmU5M2ExNmM1ZTk0MmRmYzhlNCIKICAgIH0KICB9Cn0="),
    AMETHYST("Amethyst", ChatFormatting.DARK_PURPLE, 0xFFAA00AA,
            "ewogICJ0aW1lc3RhbXAiIDogMTYxODA4Mzg2Mjc2NCwKICAicHJvZmlsZUlkIiA6ICJmMGIzYmRkMjEwNDg0Y2VlYjZhNTQyYmZiOGEyNTdiMiIsCiAgInByb2ZpbGVOYW1lIiA6ICJBbm9uaW1ZVFQiLAogICJzaWduYXR1cmVSZXF1aXJlZCIgOiB0cnVlLAogICJ0ZXh0dXJlcyIgOiB7CiAgICAiU0tJTiIgOiB7CiAgICAgICJ1cmwiIDogImh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvN2ExZWU1ZmZjZTA0ZWI3ZGE1OTJkNDI0MTRmZjM1ZTFiZjM4MTk0ZDZiODJlMzEwZGJjNjI2MWI0N2ZiOWM5MSIKICAgIH0KICB9Cn0=");

    /** 80 Fine gemstones craft into 1 Flawless gemstone. */
    public static final int FINE_PER_FLAWLESS = 80;

    public final String displayName;
    public final ChatFormatting chatColor;
    /** ARGB colour for HUD text (26.x text rendering requires an explicit alpha channel). */
    public final int argb;
    private final String textureBase64;
    private ItemStack icon;

    Gemstone(String displayName, ChatFormatting chatColor, int argb, String textureBase64) {
        this.displayName = displayName;
        this.chatColor = chatColor;
        this.argb = argb;
        this.textureBase64 = textureBase64;
    }

    public String tag(Tier tier) {
        return tier.name() + "_" + name() + "_GEM";
    }

    /** Lazily built (must be created on the render thread, after registries are bootstrapped). */
    public ItemStack icon() {
        if (icon == null) {
            // Stable per-gem UUID so the skin cache treats each head as the same "player" every frame.
            UUID id = UUID.nameUUIDFromBytes(("gemtracker:" + name()).getBytes(StandardCharsets.UTF_8));
            PropertyMap properties = new PropertyMap(
                    ImmutableMultimap.of("textures", new Property("textures", textureBase64)));
            GameProfile profile = new GameProfile(id, "GemTracker", properties);

            ItemStack stack = new ItemStack(Items.PLAYER_HEAD);
            stack.set(DataComponents.PROFILE, ResolvableProfile.createResolved(profile));
            icon = stack;
        }
        return icon;
    }

    public enum Tier {
        FINE("Fine"),
        FLAWLESS("Flawless");

        public final String displayName;

        Tier(String displayName) {
            this.displayName = displayName;
        }
    }
}
