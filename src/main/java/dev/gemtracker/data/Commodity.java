package dev.gemtracker.data;

import com.google.common.collect.ImmutableMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/**
 * Every tracked commodity. Head textures are Hypixel SkyBlock's original skull textures for the
 * lower-tier item (as recorded in the NotEnoughUpdates item repo; Hypixel now serves these items as
 * resource-pack paper items, but the classic heads are still the recognisable icon set).
 */
public enum Commodity {
    AMBER(Category.MF_GEMS, "Amber", 0xFFFFAA00, "FINE_AMBER_GEM", "FLAWLESS_AMBER_GEM",
            "ewogICJ0aW1lc3RhbXAiIDogMTYxODA4Mzg0Njc1MCwKICAicHJvZmlsZUlkIiA6ICIyNzc1MmQ2ZTUyYmM0MzVjYmNhOWQ5NzY1MjQ2YWNhNSIsCiAgInByb2ZpbGVOYW1lIiA6ICJkZW1pbWVkIiwKICAic2lnbmF0dXJlUmVxdWlyZWQiIDogdHJ1ZSwKICAidGV4dHVyZXMiIDogewogICAgIlNLSU4iIDogewogICAgICAidXJsIiA6ICJodHRwOi8vdGV4dHVyZXMubWluZWNyYWZ0Lm5ldC90ZXh0dXJlLzRiMWNjZTIyZGUxOWVkNjcyN2FiYzVlNmMyZDU3ODY0Yzg3MWE0NGM5NTZiYmUyZWIzOTYwMjY5YjY4NmI4YjMiCiAgICB9CiAgfQp9"),
    SAPPHIRE(Category.MF_GEMS, "Sapphire", 0xFF55FFFF, "FINE_SAPPHIRE_GEM", "FLAWLESS_SAPPHIRE_GEM",
            "ewogICJ0aW1lc3RhbXAiIDogMTYxODA4MzkwNDYxNSwKICAicHJvZmlsZUlkIiA6ICJmMjU5MTFiOTZkZDU0MjJhYTcwNzNiOTBmOGI4MTUyMyIsCiAgInByb2ZpbGVOYW1lIiA6ICJmYXJsb3VjaDEwMCIsCiAgInNpZ25hdHVyZVJlcXVpcmVkIiA6IHRydWUsCiAgInRleHR1cmVzIiA6IHsKICAgICJTS0lOIiA6IHsKICAgICAgInVybCIgOiAiaHR0cDovL3RleHR1cmVzLm1pbmVjcmFmdC5uZXQvdGV4dHVyZS8zNjE2MWRhYTM1ODllYzljODE4NzQ1OWFjMzZmZDRkZDI2NDZjMDQwNjc4ZDNiZmFjYjcyYTIyMTBjNmM4MDFjIgogICAgfQogIH0KfQ=="),
    JADE(Category.MF_GEMS, "Jade", 0xFF55FF55, "FINE_JADE_GEM", "FLAWLESS_JADE_GEM",
            "ewogICJ0aW1lc3RhbXAiIDogMTYxODA4Mzg3NjAxNywKICAicHJvZmlsZUlkIiA6ICI0ZTMwZjUwZTdiYWU0M2YzYWZkMmE3NDUyY2ViZTI5YyIsCiAgInByb2ZpbGVOYW1lIiA6ICJfdG9tYXRvel8iLAogICJzaWduYXR1cmVSZXF1aXJlZCIgOiB0cnVlLAogICJ0ZXh0dXJlcyIgOiB7CiAgICAiU0tJTiIgOiB7CiAgICAgICJ1cmwiIDogImh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvYjI4ZjFjMGM1MDkyZTEyZDMzNzcwZGY0NWM1ODQ1YTk2MTA4ODYwMzliMzRhYmU5M2ExNmM1ZTk0MmRmYzhlNCIKICAgIH0KICB9Cn0="),
    AMETHYST(Category.MF_GEMS, "Amethyst", 0xFFAA00AA, "FINE_AMETHYST_GEM", "FLAWLESS_AMETHYST_GEM",
            "ewogICJ0aW1lc3RhbXAiIDogMTYxODA4Mzg2Mjc2NCwKICAicHJvZmlsZUlkIiA6ICJmMGIzYmRkMjEwNDg0Y2VlYjZhNTQyYmZiOGEyNTdiMiIsCiAgInByb2ZpbGVOYW1lIiA6ICJBbm9uaW1ZVFQiLAogICJzaWduYXR1cmVSZXF1aXJlZCIgOiB0cnVlLAogICJ0ZXh0dXJlcyIgOiB7CiAgICAiU0tJTiIgOiB7CiAgICAgICJ1cmwiIDogImh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvN2ExZWU1ZmZjZTA0ZWI3ZGE1OTJkNDI0MTRmZjM1ZTFiZjM4MTk0ZDZiODJlMzEwZGJjNjI2MWI0N2ZiOWM5MSIKICAgIH0KICB9Cn0="),
    UMBER(Category.DWARVEN_METALS, "Umber", 0xFFD08A4E, "ENCHANTED_UMBER", "REFINED_UMBER",
            "ewogICJ0aW1lc3RhbXAiIDogMTcwODkxOTkwOTI3NiwKICAicHJvZmlsZUlkIiA6ICJkNWMyZjNmZWY2NjM0ZDk4OGFmMmJjMDkwNGEzMzAzNSIsCiAgInByb2ZpbGVOYW1lIiA6ICJCTU1HQSIsCiAgInNpZ25hdHVyZVJlcXVpcmVkIiA6IHRydWUsCiAgInRleHR1cmVzIiA6IHsKICAgICJTS0lOIiA6IHsKICAgICAgInVybCIgOiAiaHR0cDovL3RleHR1cmVzLm1pbmVjcmFmdC5uZXQvdGV4dHVyZS8yZGZhNTMxYjE4YWU4MjI3NzAwZGQyNDY0OTg3ZDcyYWFhYzE2MGRkNGE2YzRmMzAwNjdmMmU1ZjFmMjEwMWU5IgogICAgfQogIH0KfQ=="),
    TUNGSTEN(Category.DWARVEN_METALS, "Tungsten", 0xFFB9C7DB, "ENCHANTED_TUNGSTEN", "REFINED_TUNGSTEN",
            "ewogICJ0aW1lc3RhbXAiIDogMTcwODkxNDY2MjE1NCwKICAicHJvZmlsZUlkIiA6ICJlNzhjY2YyNjMxZTY0MjJkOGY1YzE3ZTliZGQ3N2RjOCIsCiAgInByb2ZpbGVOYW1lIiA6ICJEQU5JRUwxOTB5IiwKICAic2lnbmF0dXJlUmVxdWlyZWQiIDogdHJ1ZSwKICAidGV4dHVyZXMiIDogewogICAgIlNLSU4iIDogewogICAgICAidXJsIiA6ICJodHRwOi8vdGV4dHVyZXMubWluZWNyYWZ0Lm5ldC90ZXh0dXJlLzJhNDQxY2IxOTQxZDMyYWQ3ZGQyNTVlMDU3ZjJkZDM1Mjk5MDQ2Y2FhYTU0NGJlOTY4ZTBiNzRkNjlmNzE5OWQiCiAgICB9CiAgfQp9"),
    /** Not a real item: Umber and Tungsten mined in your actual (or chosen) ratio, priced as a blend of both. */
    HYBRID(Category.DWARVEN_METALS, "Hybrid", 0xFFE3B778, null, null, null);

    public final Category category;
    public final String displayName;
    /** ARGB colour for HUD and chat text (26.x text rendering requires an explicit alpha channel). */
    public final int argb;
    private final String lowTag;
    private final String highTag;
    private final String textureBase64;
    private ItemStack icon;

    Commodity(Category category, String displayName, int argb, String lowTag, String highTag, String textureBase64) {
        this.category = category;
        this.displayName = displayName;
        this.argb = argb;
        this.lowTag = lowTag;
        this.highTag = highTag;
        this.textureBase64 = textureBase64;
    }

    /** The exact Coflnet / SkyBlock item tag for one tier. */
    public String tag(Tier tier) {
        return tier == Tier.LOW ? lowTag : highTag;
    }

    /** Enchanted metal consumed by one key (forge recipe: 192 Enchanted + 1 Bejeweled Handle, 30 s). */
    public static final int KEY_ENCHANTED = 192;
    /** Bazaar id of the Bejeweled Handle each key also consumes. */
    public static final String HANDLE_TAG = "BEJEWELED_HANDLE";

    /** Only the Dwarven metals have a corpse key (UMBER_KEY, TUNGSTEN_KEY). */
    public boolean hasKey() {
        return category == Category.DWARVEN_METALS && !isHybrid();
    }

    /** The blended Umber + Tungsten entry: it has no Bazaar products of its own. */
    public boolean isHybrid() {
        return this == HYBRID;
    }

    /** Every commodity that is an actual SkyBlock item (everything except Hybrid). */
    public static List<Commodity> real() {
        return java.util.Arrays.stream(values()).filter(c -> !c.isHybrid()).toList();
    }

    public String keyTag() {
        return hasKey() ? name() + "_KEY" : null;
    }

    public static List<Commodity> of(Category category) {
        return category.commodities();
    }

    /** Lazily built (must be created on the render thread, after registries are bootstrapped). */
    public ItemStack icon() {
        if (icon == null && isHybrid()) {
            icon = new ItemStack(Items.IRON_INGOT);
        } else if (icon == null) {
            // Stable per-item UUID so the skin cache treats each head as the same "player" every frame.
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
}
