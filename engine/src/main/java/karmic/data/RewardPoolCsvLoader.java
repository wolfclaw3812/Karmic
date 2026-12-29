package karmic.data;

import karmic.engine.EngineContracts.Element;
import karmic.engine.EngineContracts.Reward;
import karmic.engine.NumericValues;
import karmic.engine.WarningLog;
import karmic.run.RewardPoolCatalog;
import karmic.run.RewardQuality;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Set;

public final class RewardPoolCsvLoader {
    private static final Pattern POOL_FILE_NAME = Pattern.compile(
        "^pool_realm([1-5])_(low|medium|high|exceptional)\\.csv$",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern BACKUP_POOL_FILE_NAME = Pattern.compile(
        "^pool_backup\\.csv$",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern NAMED_POOL_FILE_NAME = Pattern.compile(
        "^pool_([a-z0-9_]+)\\.csv$",
        Pattern.CASE_INSENSITIVE
    );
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
        return loadPools(sources, null);
    }

    public Map<Path, List<Reward>> loadPools(List<Path> sources, Set<String> knownRewardIds) throws IOException {
        Map<Path, List<Reward>> pools = new LinkedHashMap<>();

        for (Path source : sources) {
            List<Reward> entries = new ArrayList<>();
            pools.put(source, entries);
            Set<String> validRewardIds = new HashSet<>();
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
                if (knownRewardIds != null && !knownRewardIds.contains(reward.id())) {
                    warningLog.record(source.toString(), location, "unknown reward_id: " + reward.id());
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

    public RewardPoolCatalog loadCatalog(List<Path> sources) throws IOException {
        return loadCatalog(sources, null);
    }

    public RewardPoolCatalog loadCatalog(List<Path> sources, Set<String> knownRewardIds) throws IOException {
        Map<RewardPoolCatalog.PoolKey, Path> poolFiles = new LinkedHashMap<>();
        Map<String, Path> namedPoolFiles = new LinkedHashMap<>();
        Path backupFile = null;
        for (Path source : sources) {
            String fileName = source.getFileName().toString();
            if (BACKUP_POOL_FILE_NAME.matcher(fileName).matches()) {
                if (backupFile != null) {
                    warningLog.record(source.toString(), "filename",
                        "duplicate backup reward pool; using " + backupFile);
                } else {
                    backupFile = source;
                }
                continue;
            }

            Matcher matcher = POOL_FILE_NAME.matcher(fileName);
            if (matcher.matches()) {
                int realm = Integer.parseInt(matcher.group(1));
                RewardQuality quality = RewardQuality.valueOf(matcher.group(2).toUpperCase());
                RewardPoolCatalog.PoolKey key = new RewardPoolCatalog.PoolKey(realm, quality);
                Path previous = poolFiles.putIfAbsent(key, source);
                if (previous != null) {
                    warningLog.record(source.toString(), "filename",
                        "duplicate reward pool for Realm " + realm + " " + quality + "; using " + previous);
                }
                continue;
            }

            Matcher namedMatcher = NAMED_POOL_FILE_NAME.matcher(fileName);
            if (namedMatcher.matches() && !fileName.toLowerCase(java.util.Locale.ROOT).startsWith("pool_realm")) {
                String poolName = namedMatcher.group(1).toLowerCase(java.util.Locale.ROOT);
                Path previous = namedPoolFiles.putIfAbsent(poolName, source);
                if (previous != null) {
                    warningLog.record(source.toString(), "filename",
                        "duplicate named reward pool '" + poolName + "'; using " + previous);
                }
                continue;
            }

            warningLog.record(source.toString(), "filename",
                "reward pool filename must match pool_realm<1-5>_<low|medium|high|exceptional>.csv, pool_backup.csv, or pool_<name>.csv");
        }

        List<Path> filesToParse = new ArrayList<>(poolFiles.values());
        filesToParse.addAll(namedPoolFiles.values());
        if (backupFile != null) {
            filesToParse.add(backupFile);
        }
        Map<Path, List<Reward>> parsedPools = loadPools(filesToParse, knownRewardIds);
        Map<RewardPoolCatalog.PoolKey, List<Reward>> catalogPools = new LinkedHashMap<>();
        poolFiles.forEach((key, path) -> catalogPools.put(key, parsedPools.getOrDefault(path, List.of())));
        Map<String, List<Reward>> catalogNamedPools = new LinkedHashMap<>();
        namedPoolFiles.forEach((name, path) -> catalogNamedPools.put(name, parsedPools.getOrDefault(path, List.of())));
        List<Reward> backupRewards = backupFile != null ? parsedPools.getOrDefault(backupFile, List.of()) : List.of();
        return new RewardPoolCatalog(catalogPools, backupRewards, catalogNamedPools);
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
