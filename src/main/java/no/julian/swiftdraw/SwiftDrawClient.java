package no.julian.swiftdraw;

import net.fabricmc.api.ClientModInitializer;
import no.julian.swiftdraw.config.SwiftDrawConfig;
import no.julian.swiftdraw.diag.SwiftDrawCommand;

public final class SwiftDrawClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        if (SwiftDrawConfig.get().diagnosticsCommand) {
            SwiftDrawCommand.register();
        }
    }
}
