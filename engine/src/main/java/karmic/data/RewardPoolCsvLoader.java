package karmic.data;

import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.Reward;
import karmic.engine.NumericValues;
import karmic.engine.WarningLog;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class RewardPoolCsvLoader {
    private static final List<String> REQUIRED_HEADERS = List.of(
        "reward_id",
        "base_drop_rate",
        "metal_mod",
        "wood_mod",
        "water_mod",
        "fire_mod",
        "earth_mod"
    );

    private final WarningLog warningLog;

    public RewardPoolCsvLoader(WarningLog warningLog) {
        this.warningLog = warningLog;
    }

    public Map<Path, List<Reward>> loadPools(List<Path> sources) throws IOException {
        Map<Path, List<Reward>> pools = new LinkedHashMap<>();
        Set<String> validRewardIds = new HashSet<>();

        for (Path source : sources) {
            List<Reward> entries = new ArrayList<>();
            pools.put(source, entries);
            List<String> headers;
            List<CSVRecord> records;
            try (Reader reader = Files.newBufferedReader(source);
                 CSVParser parser = CSVFormat.DEFAULT.builder()
                     .setHeader()
                     .setSkipHeaderRecord(true)
                     .setIgnoreEmptyLines(true)
                     .build()
                     .parse(reader)) {
                headers = parser.getHeaderNames();
                records = parser.getRecords();
            } catch (IOException | IllegalArgumentException exception) {
                warningLog.record(source.toString(), null, "could not parse reward pool: " + exception.getMessage());
                continue;
            }

            if (!headers.containsAll(REQUIRED_HEADERS)) {
                warningLog.record(source.toString(), "header", "missing one or more required reward pool columns");
                continue;
            }

            for (CSVRecord record : records) {
                if (record.toList().stream().allMatch(String::isBlank)) {
                    continue;
                }
                String location = "record " + record.getRecordNumber();
                if (!record.isConsistent()) {
                    warningLog.record(source.toString(), location, "column count does not match the header");
                    continue;
                }

                Reward reward = parseRecord(source, location, record);
                if (reward == null) {
                    continue;
                }
                if (!validRewardIds.add(reward.id())) {
                    warningLog.record(source.toString(), location, "duplicate valid reward ID: " + reward.id());
                    continue;
                }
                entries.add(reward);
            }
        }

        Map<Path, List<Reward>> immutablePools = new LinkedHashMap<>();
        pools.forEach((source, rewards) -> immutablePools.put(source, List.copyOf(rewards)));
        return Map.copyOf(immutablePools);
    }

    private Reward parseRecord(Path source, String location, CSVRecord record) throws IOException {
        String id = record.get("reward_id").trim();
        if (id.isEmpty()) {
            warningLog.record(source.toString(), location, "reward_id must not be blank");
            return null;
        }

        Map<String, Double> values = new HashMap<>();
        for (String header : REQUIRED_HEADERS.subList(1, REQUIRED_HEADERS.size())) {
            String rawValue = record.get(header).trim();
            double parsed;
            try {
                parsed = Double.parseDouble(rawValue);
            } catch (NumberFormatException exception) {
                warningLog.record(source.toString(), location, header + " is not numeric");
                return null;
            }
            boolean wasNonFinite = !Double.isFinite(parsed);
            parsed = NumericValues.finiteOrMaximum(
                parsed, Integer.MAX_VALUE, warningLog, source.toString(), location + "." + header
            );
            if (!wasNonFinite && Math.abs(parsed) > Integer.MAX_VALUE) {
                warningLog.record(source.toString(), location, header + " exceeds the supported numeric maximum");
                return null;
            }
            if ("base_drop_rate".equals(header) && parsed < 0) {
                warningLog.record(source.toString(), location, "base_drop_rate must not be negative");
                return null;
            }
            values.put(header, parsed);
        }

        Map<Element, Double> modifiers = new HashMap<>();
        modifiers.put(Element.METAL, values.get("metal_mod"));
        modifiers.put(Element.WOOD, values.get("wood_mod"));
        modifiers.put(Element.WATER, values.get("water_mod"));
        modifiers.put(Element.FIRE, values.get("fire_mod"));
        modifiers.put(Element.EARTH, values.get("earth_mod"));
        return new Reward(id, values.get("base_drop_rate"), modifiers);
    }
}
