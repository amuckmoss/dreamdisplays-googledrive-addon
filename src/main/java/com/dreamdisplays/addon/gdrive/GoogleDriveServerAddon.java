package com.dreamdisplays.addon.gdrive;

import com.dreamdisplays.api.addon.Addon;
import com.dreamdisplays.api.addon.AddonContext;
import com.dreamdisplays.api.addon.AddonLifecycle;
import com.dreamdisplays.api.addon.AddonSide;
import com.dreamdisplays.api.addon.OnDisplayCreated;
import com.dreamdisplays.api.addon.OnDisplayRemoved;
import com.dreamdisplays.api.addon.OnUrlChanged;
import com.dreamdisplays.api.media.source.ResolvedMedia;
import com.dreamdisplays.api.server.ServerDisplay;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Server-side Addon handler for Google Drive links.
 * Proactively discovers duration on the server side and feeds it into TimelineManager,
 * ensuring the 5-second buffer hold and frame-accurate timeline synchronization trigger
 * flawlessly across all players on Fabric, Forge, NeoForge, and Paper/Spigot/Folia servers.
 */
@Addon(
        id = "dreamdisplays-gdrive-server",
        name = "DreamDisplays-GDrive-PlayBack-Addon (Server)",
        version = "1.0.1",
        description = "Server-side synchronization coordinator for Google Drive videos.",
        side = AddonSide.SERVER
)
public class GoogleDriveServerAddon implements AddonLifecycle {

    private static final Logger LOGGER = LoggerFactory.getLogger(GoogleDriveServerAddon.class);

    private static final String[] SERVER_PACKAGE_PREFIXES = {
            "com.dreamdisplays.platform.server",
            "com.dreamdisplays.platform.v1_20_1.server"
    };

    private ExecutorService serverWorker;

    private synchronized ExecutorService getWorker() {
        if (serverWorker == null || serverWorker.isShutdown()) {
            serverWorker = Executors.newCachedThreadPool(r -> {
                Thread t = new Thread(r, "GDrive-Server-Sync");
                t.setDaemon(true);
                return t;
            });
        }
        return serverWorker;
    }

    @Override
    public synchronized void onEnable(AddonContext context) {
        LOGGER.info("[GDrive Server Addon] Enabled DreamDisplays-GDrive-PlayBack-Addon v1.0.1 on server side.");
        getWorker();
    }

    @Override
    public synchronized void onDisable() {
        LOGGER.info("[GDrive Server Addon] Disabled on server side.");
        if (serverWorker != null) {
            serverWorker.shutdownNow();
            serverWorker = null;
        }
    }

    @OnUrlChanged
    public void onUrlChanged(ServerDisplay display, String newUrl) {
        if (GoogleDriveUrlHelper.isGoogleDriveUrl(newUrl)) {
            String fileId = GoogleDriveUrlHelper.extractFileId(newUrl);
            LOGGER.info("[GDrive Server Addon] Google Drive video set on display {} (mode={}): fileId={}. Initializing server-side 5-second buffer synchronization...",
                    display.getId(), display.getMode(), fileId);

            UUID displayId = display.getId();
            UUID ownerId = display.getOwnerId();

            getWorker().submit(() -> {
                try {
                    long durationMs = GoogleDriveApiClient.probeDurationMs(fileId);
                    if (durationMs > 0L) {
                        reportDurationToServer(displayId, ownerId, durationMs);
                    }
                } catch (Throwable t) {
                    LOGGER.debug("[GDrive Server Addon] Server async duration note: {}", t.getMessage());
                }
            });
        }
    }

    /**
     * Reports discovered duration to DreamDisplays' server-side DisplayManager and TimelineManager.
     * Supports both standard server packages (Fabric, Forge, NeoForge, Paper 1.21.11+) and
     * legacy Paper/Spigot packages (com.dreamdisplays.platform.v1_20_1.server.*).
     */
    static boolean reportDurationToServer(UUID displayId, UUID ownerId, long durationMs) {
        for (String pkg : SERVER_PACKAGE_PREFIXES) {
            try {
                Class<?> dmClass = Class.forName(pkg + ".managers.DisplayManager");
                Field dmInstField = dmClass.getField("INSTANCE");
                Object dmInstance = dmInstField.get(null);
                Method getDisplayData = dmClass.getMethod("getDisplayData", UUID.class);
                Object data = getDisplayData.invoke(dmInstance, displayId);
                if (data == null) {
                    continue;
                }

                LOGGER.info("[GDrive Server Addon] Server discovered duration for display {}: {}ms. Reporting to TimelineManager ({}).",
                        displayId, durationMs, pkg);

                try {
                    Class<?> dataClass = Class.forName(pkg + ".datatypes.display.DisplayData");
                    Class<?> tmClass = Class.forName(pkg + ".playback.TimelineManager");
                    Object tmInstance = tmClass.getField("INSTANCE").get(null);
                    Method onDurationReported = tmClass.getMethod("onDurationReported", dataClass, UUID.class, long.class);
                    onDurationReported.invoke(tmInstance, data, ownerId, durationMs);
                } catch (Throwable t) {
                    LOGGER.debug("[GDrive Server Addon] TimelineManager duration report note: {}", t.getMessage());
                }

                try {
                    Method getDuration = data.getClass().getMethod("getDuration");
                    Object currentDur = getDuration.invoke(data);
                    if (!(currentDur instanceof Long) || (Long) currentDur <= 0L) {
                        Method setDuration = data.getClass().getMethod("setDuration", Long.class);
                        setDuration.invoke(data, durationMs * 1_000_000L);
                    }
                } catch (Throwable t) {
                    LOGGER.debug("[GDrive Server Addon] DisplayData setDuration note: {}", t.getMessage());
                }
                return true;
            } catch (ClassNotFoundException ignored) {
                // Expected when checking legacy vs modern Paper package
            } catch (Throwable t) {
                LOGGER.debug("[GDrive Server Addon] Duration sync bridge note ({}): {}", pkg, t.getMessage());
            }
        }
        return false;
    }

    @OnDisplayCreated
    public void onDisplayCreated(ServerDisplay display) {
        LOGGER.debug("[GDrive Server Addon] Display created: {}", display.getId());
    }

    @OnDisplayRemoved
    public void onDisplayRemoved(ServerDisplay display) {
        LOGGER.debug("[GDrive Server Addon] Display removed: {}", display.getId());
    }
}
