package org.mtr.catenarytool.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.TitleScreen;
import org.mtr.catenarytool.MtrCatenaryTool;
import org.mtr.catenarytool.client.screen.DependencyErrorScreen;

public final class CatenaryToolClient implements ClientModInitializer {

    private static boolean dependencyScreenShown = false;

    @Override
    public void onInitializeClient() {
        ClientHooks.refreshCompatibility();
        MtrCatenaryTool.refreshDependencyReport();
        EditorHud.register();
        KeyBindings.register();
        ClientGeneration.registerClient();
        CatenaryGhostRenderer.register();
        ClientTickEvents.END_CLIENT_TICK.register(CatenaryToolClient::checkDependencies);
        MtrCatenaryTool.LOGGER.info("MTR-catenary-tool client initialized");
    }

    private static void checkDependencies(MinecraftClient client) {
        if (dependencyScreenShown || client.currentScreen == null) {
            return;
        }
        if (!(client.currentScreen instanceof TitleScreen)) {
            return;
        }
        ClientHooks.refreshCompatibility();
        if (ClientHooks.compatibility().ok()) {
            return;
        }
        dependencyScreenShown = true;
        client.setScreen(new DependencyErrorScreen(client.currentScreen, ClientHooks.compatibility()));
    }
}
