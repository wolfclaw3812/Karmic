package karmic.meta;

import com.fasterxml.jackson.databind.ObjectMapper;
import karmic.combat.BuiltInCombatEffects;
import karmic.engine.EffectRegistries;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class RunStartEffectCatalog {
    private RunStartEffectCatalog() {}

    public static String javascript() throws IOException {
        EffectRegistries registries = new EffectRegistries();
        registries.initialize(BuiltInCombatEffects.defaultDefinitions());
        String ids = new ObjectMapper().writeValueAsString(registries.runStart().ids().stream().sorted().toList());
        return "window.KarmicRunStartEffects = " + ids + ";\n";
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            throw new IllegalArgumentException("Expected the output JavaScript file path");
        }
        Files.writeString(Path.of(args[0]), javascript());
    }
}
