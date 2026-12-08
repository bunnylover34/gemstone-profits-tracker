package dev.gemtracker.hud;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;

/** Where the price HUD is drawn. */
public enum Visibility {
    /** Only while your own inventory (E) is open. */
    INVENTORY("Inventory", "Show: Inventory"),
    /** Your inventory plus any chest-style menu (Bazaar, storage, sacks…). */
    MENUS("Menus", "Show: All menus"),
    /** Always on screen, like a normal HUD element. */
    ALWAYS("Always", "Show: Always");

    public final String displayName;
    public final String buttonLabel;

    Visibility(String displayName, String buttonLabel) {
        this.displayName = displayName;
        this.buttonLabel = buttonLabel;
    }

    public Visibility next() {
        return values()[(ordinal() + 1) % values().length];
    }

    /** Whether the HUD should be drawn on top of this screen. */
    public boolean showsOn(Screen screen) {
        return switch (this) {
            case INVENTORY -> screen instanceof InventoryScreen || screen instanceof CreativeModeInventoryScreen;
            case MENUS -> screen instanceof AbstractContainerScreen<?>;
            case ALWAYS -> false; // drawn by the normal HUD layer instead
        };
    }
}
