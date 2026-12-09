package dev.gemtracker;

import dev.gemtracker.command.GemCommands;
import dev.gemtracker.command.SuggestCommands;
import dev.gemtracker.config.GemTrackerConfig;
import dev.gemtracker.data.PriceFetcher;
import dev.gemtracker.hud.CounterHud;
import dev.gemtracker.hud.GemHud;
import dev.gemtracker.hud.MoneyHud;
import dev.gemtracker.track.MiningCounter;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class GemTrackerClient implements ClientModInitializer {
    public static final String MOD_ID = "gemtracker";
    public static final Logger LOGGER = LoggerFactory.getLogger("GemTracker");

    private static GemTrackerConfig config;
    private static final PriceFetcher PRICES = new PriceFetcher();
    private static volatile Screen pendingScreen;

    @Override
    public void onInitializeClient() {
        config = GemTrackerConfig.load();
        SuggestCommands.init();
        MiningCounter.load();

        // Draw just below the chat layer: above the vanilla HUD, but open chat stays readable.
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
                Identifier.fromNamespaceAndPath(MOD_ID, "gem_profit_tracker"), GemHud::extractRenderState);

        // The items-per-hour counter is always visible (it is only drawn once something has been collected).
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
                Identifier.fromNamespaceAndPath(MOD_ID, "mining_counter"), CounterHud::extractRenderState);
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
                Identifier.fromNamespaceAndPath(MOD_ID, "money_per_hour"), MoneyHud::extractRenderState);
        ClientReceiveMessageEvents.GAME.register(MiningCounter::onChat);

        // Inventory / menu mode: draw on top of the screen after it has drawn itself (slots, items).
        // Registered for every screen; drawOverScreen checks the current visibility setting each frame.
        ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
            if (screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) {
                ScreenEvents.afterExtract(screen).register((s, g, mouseX, mouseY, delta) -> {
                    GemHud.drawOverScreen(g);
                    CounterHud.drawOverScreen(g);
                    MoneyHud.drawOverScreen(g);
                });
            }
        });

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> {
            GemCommands.register(dispatcher);
            SuggestCommands.register(dispatcher);
        });

        // A command runs while the chat screen is still open; open our screen on the next tick
        // so the closing chat screen doesn't immediately replace it.
        ClientTickEvents.END_CLIENT_TICK.register(MiningCounter::tick);
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            Screen s = pendingScreen;
            if (s != null) {
                pendingScreen = null;
                mc.gui.setScreen(s);
            }
        });

        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> {
            config.save();
            MiningCounter.save();
            PRICES.shutdown();
            SuggestCommands.shutdown();
        });

        PRICES.start(); // fetch now, then every 60 minutes
    }

    public static GemTrackerConfig config() {
        return config;
    }

    public static PriceFetcher prices() {
        return PRICES;
    }

    public static void openScreenNextTick(Screen screen) {
        pendingScreen = screen;
    }

    /** Manual refresh; optionally reports the result in chat. */
    public static void refresh(boolean notify) {
        boolean queued = PRICES.refreshNow(notify ? GemTrackerClient::chatFromAnyThread : null);
        if (notify) {
            chatFromAnyThread(queued ? "Refreshing gemstone prices…" : "A refresh is already running.");
        }
    }

    private static void chatFromAnyThread(String message) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player != null) {
                mc.player.sendSystemMessage(GemCommands.prefix()
                        .append(Component.literal(message).withStyle(ChatFormatting.GRAY)));
            }
        });
    }
}
