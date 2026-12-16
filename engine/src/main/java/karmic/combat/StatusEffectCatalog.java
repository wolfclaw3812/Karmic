package karmic.combat;

import com.fasterxml.jackson.databind.ObjectMapper;
import karmic.engine.EffectRegistries;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class StatusEffectCatalog {
    private StatusEffectCatalog() {}

    public static String javascript() throws IOException {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());
        String ids = new ObjectMapper().writeValueAsString(registries.status().ids().stream().sorted().toList());
        return "window.KarmicStatusEffects = " + ids + ";\n";
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            throw new IllegalArgumentException("Expected the output JavaScript file path");
        }
        Files.writeString(Path.of(args[0]), javascript());
    }
}
