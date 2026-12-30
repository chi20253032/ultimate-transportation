package dev.ut.client.webui;

import dev.ut.client.phone.PhoneScreen;
import dev.ut.client.screen.DestinationMapScreen;
import dev.ut.client.screen.NaviScreen;
import dev.ut.client.screen.VehicleControlScreen;
import dev.ut.network.DestinationListPayload;
import dev.ut.network.VehicleSyncPayload;
import dev.ut.phone.PhoneChatDataPayload;
import dev.ut.phone.PhoneDataPayload;
import net.minecraft.client.gui.screen.Screen;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Screen factories (improvement session 3, team N): every migrated
 * GUI opens as its Web UI version when the backend is available and
 * as the original vanilla screen otherwise — one call site, both
 * implementations stay fully functional.
 */
public final class WebScreens {
    private WebScreens() {
    }

    public static Screen phone(PhoneDataPayload data, PhoneChatDataPayload chat, int tab) {
        return WebUi.isAvailable()
                ? new WebPhoneScreen(data, chat, tab)
                : new PhoneScreen(data, chat, tab);
    }

    public static Screen control(UUID vehicleUuid,
                                 Supplier<VehicleSyncPayload.Entry> stateSupplier) {
        return WebUi.isAvailable()
                ? new WebControlScreen(vehicleUuid, stateSupplier)
                : new VehicleControlScreen(vehicleUuid, stateSupplier);
    }

    public static Screen map(DestinationListPayload payload) {
        return WebUi.isAvailable()
                ? new WebMapScreen(payload)
                : new DestinationMapScreen(payload);
    }

    public static Screen navi() {
        return WebUi.isAvailable()
                ? new WebNaviScreen()
                : new NaviScreen();
    }
}
