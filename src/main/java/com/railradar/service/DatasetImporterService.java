package com.railradar.service;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.railradar.model.Station;
import com.railradar.model.TrainSchedule;
import com.railradar.repository.StationRepository;
import com.railradar.repository.TrainScheduleRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.File;
import java.util.*;

@Service
public class DatasetImporterService {

    private final StationRepository stationRepo;
    private final TrainScheduleRepository scheduleRepo;
    private final PlatformTransactionManager txManager;
    private final TrainDataPatchService patchService;

    @PersistenceContext
    private EntityManager entityManager;

    public DatasetImporterService(StationRepository stationRepo,
                                  TrainScheduleRepository scheduleRepo,
                                  PlatformTransactionManager txManager,
                                  TrainDataPatchService patchService) {
        this.stationRepo = stationRepo;
        this.scheduleRepo = scheduleRepo;
        this.txManager = txManager;
        this.patchService = patchService;
    }

    private record RawStop(long id, String trainNo, String trainName, String stationCode, String arrival, String departure, int day) {}

    @Async
    @EventListener(ApplicationReadyEvent.class)
    public void importDataIfEmpty() {
        TransactionTemplate txTemplate = new TransactionTemplate(txManager);
        txTemplate.executeWithoutResult(status -> {
            try {
                ObjectMapper mapper = new ObjectMapper();

                if (stationRepo.count() == 0) {
                    File stFile = new File("data/stations.json");
                    if (stFile.exists()) {
                        JsonNode root = mapper.readTree(stFile);
                        JsonNode features = root.has("features") ? root.get("features") : root;
                        List<Station> batch = new ArrayList<>(500);
                        int totalStations = 0;

                        for (JsonNode node : features) {
                            JsonNode props = node.has("properties") ? node.get("properties") : node;
                            JsonNode geom = node.get("geometry");

                            String code = props.path("code").asText("").trim();
                            String name = props.path("name").asText("").trim();
                            if (code.isEmpty() || name.isEmpty()) continue;

                            double lng = 0.0, lat = 0.0;
                            if (geom != null && !geom.isNull() && geom.has("coordinates") && geom.get("coordinates").isArray()) {
                                lng = geom.get("coordinates").get(0).asDouble(0.0);
                                lat = geom.get("coordinates").get(1).asDouble(0.0);
                            } else {
                                lat = props.path("latitude").asDouble(props.path("lat").asDouble(0.0));
                                lng = props.path("longitude").asDouble(props.path("lng").asDouble(0.0));
                            }

                            Station s = new Station();
                            s.setCode(code);
                            s.setName(name);
                            s.setLatitude(lat);
                            s.setLongitude(lng);
                            batch.add(s);

                            if (batch.size() >= 500) {
                                stationRepo.saveAll(batch);
                                stationRepo.flush();
                                entityManager.clear();
                                totalStations += batch.size();
                                batch.clear();
                            }
                        }
                        if (!batch.isEmpty()) {
                            stationRepo.saveAll(batch);
                            stationRepo.flush();
                            entityManager.clear();
                            totalStations += batch.size();
                        }
                        System.out.println("Imported Stations: " + totalStations);
                    }
                }

                if (scheduleRepo.count() == 0) {
                    File schedFile = new File("data/schedules.json");
                    if (schedFile.exists()) {
                        Map<String, List<RawStop>> byTrain = new HashMap<>();
                        JsonFactory factory = new JsonFactory();
                        try (JsonParser parser = factory.createParser(schedFile)) {
                            if (parser.nextToken() == JsonToken.START_ARRAY) {
                                while (parser.nextToken() == JsonToken.START_OBJECT) {
                                    long id = 0;
                                    String trainNo = "", trainName = "", stationCode = "", arrival = "", departure = "";
                                    int day = 1;

                                    while (parser.nextToken() != JsonToken.END_OBJECT) {
                                        String field = parser.getCurrentName();
                                        parser.nextToken();
                                        if (field == null) continue;
                                        switch (field) {
                                            case "id" -> id = parser.getValueAsLong(0);
                                            case "train_number" -> trainNo = parser.getValueAsString("");
                                            case "train_name" -> trainName = parser.getValueAsString("");
                                            case "station_code" -> stationCode = parser.getValueAsString("");
                                            case "arrival" -> arrival = parser.getValueAsString("");
                                            case "departure" -> departure = parser.getValueAsString("");
                                            case "day" -> day = parser.getValueAsInt(1);
                                            default -> parser.skipChildren();
                                        }
                                    }
                                    if (!trainNo.isEmpty() && !stationCode.isEmpty()) {
                                        byTrain.computeIfAbsent(trainNo, k -> new ArrayList<>())
                                               .add(new RawStop(id, trainNo, trainName, stationCode, arrival, departure, day));
                                    }
                                }
                            }
                        }

                        List<TrainSchedule> batch = new ArrayList<>(500);
                        int totalStops = 0;
                        for (List<RawStop> stops : byTrain.values()) {
                            stops.sort(Comparator.comparingLong(RawStop::id));
                            int seq = 1;
                            for (RawStop r : stops) {
                                TrainSchedule ts = new TrainSchedule();
                                ts.setTrainNumber(r.trainNo());
                                ts.setTrainName(r.trainName());
                                ts.setStationCode(r.stationCode());
                                ts.setArrivalTime(r.arrival());
                                ts.setDepartureTime(r.departure());
                                ts.setDayCount(r.day());
                                ts.setStopSequence(seq++);
                                batch.add(ts);

                                if (batch.size() >= 500) {
                                    scheduleRepo.saveAll(batch);
                                    scheduleRepo.flush();
                                    entityManager.clear();
                                    totalStops += batch.size();
                                    batch.clear();
                                    Thread.sleep(15);
                                }
                            }
                        }
                        if (!batch.isEmpty()) {
                            scheduleRepo.saveAll(batch);
                            scheduleRepo.flush();
                            entityManager.clear();
                            totalStops += batch.size();
                        }
                        byTrain.clear();
                        System.out.println("Imported All Train Schedules: " + totalStops);`r`n                        patchService.patchLegacyTrains();
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        });
    }
}