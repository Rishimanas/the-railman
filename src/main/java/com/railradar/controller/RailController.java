package com.railradar.controller;

import com.railradar.model.LiveTrainPositionDTO;
import com.railradar.model.PingResponseDTO;
import com.railradar.model.RouteStopDTO;
import com.railradar.model.Station;
import com.railradar.model.TrainSchedule;
import com.railradar.model.TrainSearchResultDTO;
import com.railradar.repository.StationRepository;
import com.railradar.repository.TrainScheduleRepository;
import com.railradar.service.CrowdGpsService;
import com.railradar.service.LiveRadarService;
import com.railradar.service.RapidApiLiveService;
import org.springframework.web.bind.annotation.*;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api")
@CrossOrigin(origins = "*")
public class RailController {

    private final StationRepository stationRepo;
    private final TrainScheduleRepository scheduleRepo;
    private final LiveRadarService radarService;
    private final RapidApiLiveService rapidApiService;
    private final CrowdGpsService crowdGpsService;

    public RailController(StationRepository stationRepo, TrainScheduleRepository scheduleRepo,
                          LiveRadarService radarService, RapidApiLiveService rapidApiService,
                          CrowdGpsService crowdGpsService) {
        this.stationRepo = stationRepo;
        this.scheduleRepo = scheduleRepo;
        this.radarService = radarService;
        this.rapidApiService = rapidApiService;
        this.crowdGpsService = crowdGpsService;
    }

    @GetMapping("/stations")
    public List<Station> getStationsInView(
            @RequestParam("minLat") double minLat,
            @RequestParam("maxLat") double maxLat,
            @RequestParam("minLng") double minLng,
            @RequestParam("maxLng") double maxLng) {
        return stationRepo.findByLatitudeBetweenAndLongitudeBetween(minLat, maxLat, minLng, maxLng);
    }

    @GetMapping("/stations/search")
    public List<Station> searchStations(@RequestParam("q") String query) {
        String q = query.trim().toUpperCase();
        if (q.isEmpty()) return Collections.emptyList();
        return stationRepo.findAll().stream()
                .filter(s -> s.getCode().trim().toUpperCase().contains(q) || s.getName().trim().toUpperCase().contains(q))
                .sorted((a, b) -> {
                    boolean aExact = a.getCode().trim().equalsIgnoreCase(q);
                    boolean bExact = b.getCode().trim().equalsIgnoreCase(q);
                    if (aExact != bExact) return aExact ? -1 : 1;
                    return a.getName().compareToIgnoreCase(b.getName());
                })
                .limit(15)
                .collect(Collectors.toList());
    }

    @GetMapping("/trains/between")
    public List<TrainSearchResultDTO> findTrainsBetween(
            @RequestParam("from") String fromQuery,
            @RequestParam("to") String toQuery) {

        LocalDate todayIst = LocalDate.now(ZoneId.of("Asia/Kolkata"));

        String fromCode = resolveStationCode(fromQuery);
        String toCode = resolveStationCode(toQuery);
        if (fromCode == null || toCode == null || fromCode.equalsIgnoreCase(toCode)) {
            return Collections.emptyList();
        }

        List<TrainSchedule> allSchedules = scheduleRepo.findAll();
        Map<String, List<TrainSchedule>> byTrain = new HashMap<>();
        for (TrainSchedule ts : allSchedules) {
            if (ts.getTrainNumber() != null) {
                byTrain.computeIfAbsent(ts.getTrainNumber().trim(), k -> new ArrayList<>()).add(ts);
            }
        }

        Map<String, Station> stMap = new HashMap<>();
        stationRepo.findAll().forEach(s -> stMap.put(s.getCode().trim().toUpperCase(), s));

        List<TrainSearchResultDTO> results = new ArrayList<>();

        for (Map.Entry<String, List<TrainSchedule>> entry : byTrain.entrySet()) {
            String tNo = entry.getKey();
            List<TrainSchedule> stops = entry.getValue();
            stops.sort(Comparator.comparingInt(TrainSchedule::getStopSequence));

            int fromIdx = -1;
            int toIdx = -1;
            for (int i = 0; i < stops.size(); i++) {
                String sc = stops.get(i).getStationCode() == null ? "" : stops.get(i).getStationCode().trim().toUpperCase();
                if (sc.equals(fromCode) && fromIdx == -1) fromIdx = i;
                if (sc.equals(toCode)) toIdx = i;
            }

            if (fromIdx != -1 && toIdx != -1 && fromIdx < toIdx) {
                TrainSchedule fromTs = stops.get(fromIdx);
                TrainSchedule toTs = stops.get(toIdx);

                // Check if train originated on the right day so it arrives at fromStation TODAY
                LocalDate originDate = todayIst.minusDays(Math.max(0, fromTs.getDayCount() - 1));
                String runDays = getRunningDaysForTrain(tNo);
                if (!runsOnDay(runDays, originDate.getDayOfWeek())) continue;

                String origCode = stops.get(0).getStationCode().trim().toUpperCase();
                String destCode = stops.get(stops.size() - 1).getStationCode().trim().toUpperCase();
                String origName = stMap.containsKey(origCode) ? stMap.get(origCode).getName() : origCode;
                String destName = stMap.containsKey(destCode) ? stMap.get(destCode).getName() : destCode;

                boolean isLive = radarService.getSingleTrainLivePosition(tNo) != null;

                results.add(new TrainSearchResultDTO(
                    tNo, toTs.getTrainName(), origCode, origName, destCode, destName,
                    fromTs.getDepartureTime(), toTs.getArrivalTime(), isLive, runDays
                ));
            }
        }

        results.sort((a, b) -> {
            if (a.isLiveNow != b.isLiveNow) return a.isLiveNow ? -1 : 1;
            return String.valueOf(a.fromDeparture).compareTo(String.valueOf(b.fromDeparture));
        });
        return results;
    }

    private String resolveStationCode(String input) {
        if (input == null || input.isBlank()) return null;
        String clean = input.trim().toUpperCase();
        Matcher m = Pattern.compile("\\(([A-Z0-9]{1,6})\\)").matcher(clean);
        if (m.find()) clean = m.group(1).trim();

        List<Station> allStations = stationRepo.findAll();
        for (Station s : allStations) {
            if (s.getCode().trim().equalsIgnoreCase(clean)) return s.getCode().trim().toUpperCase();
        }
        for (Station s : allStations) {
            if (s.getName().trim().toUpperCase().startsWith(clean)) return s.getCode().trim().toUpperCase();
        }
        for (Station s : allStations) {
            if (s.getName().trim().toUpperCase().contains(clean)) return s.getCode().trim().toUpperCase();
        }
        return null;
    }

    private String getRunningDaysForTrain(String trainNo) {
        Map<String, String> knownWeekly = Map.ofEntries(
            Map.entry("12245", "TUE,WED,FRI,SAT,SUN"),
            Map.entry("12246", "MON,TUE,THU,FRI,SUN"),
            Map.entry("22853", "TUE"),
            Map.entry("18507", "MON,THU,FRI"),
            Map.entry("12871", "MON,THU"),
            Map.entry("22811", "WED,SUN"),
            Map.entry("20817", "SAT"),
            Map.entry("22823", "MON,TUE,THU,FRI"),
            Map.entry("12277", "MON,TUE,WED,THU,FRI,SAT"),
            Map.entry("12278", "MON,TUE,WED,THU,FRI,SAT")
        );
        return knownWeekly.getOrDefault(trainNo, "MON,TUE,WED,THU,FRI,SAT,SUN");
    }

    private boolean runsOnDay(String runDays, DayOfWeek day) {
        return runDays.toUpperCase().contains(day.name().substring(0, 3));
    }

    @GetMapping("/trains/{trainNumber}/route")
    public List<RouteStopDTO> getTrainRoute(@PathVariable("trainNumber") String trainNumber) {
        rapidApiService.syncLiveStatusIfNeeded(trainNumber);
        List<TrainSchedule> stops = scheduleRepo.findByTrainNumberOrderByStopSequenceAsc(trainNumber);
        List<RouteStopDTO> routeResponse = new ArrayList<>();
        int seq = 1;
        for (TrainSchedule stop : stops) {
            Optional<Station> stationOpt = stationRepo.findById(stop.getStationCode());
            if (stationOpt.isPresent()) {
                Station st = stationOpt.get();
                routeResponse.add(new RouteStopDTO(
                    seq++, st.getCode(), st.getName(), st.getLatitude(), st.getLongitude(),
                    stop.getArrivalTime(), stop.getDepartureTime(), stop.getDayCount()
                ));
            }
        }
        return routeResponse;
    }

    @GetMapping("/radar/live")
    public List<LiveTrainPositionDTO> getLiveRadarTrains(
            @RequestParam("minLat") double minLat, @RequestParam("maxLat") double maxLat,
            @RequestParam("minLng") double minLng, @RequestParam("maxLng") double maxLng) {
        return radarService.getLiveTrainsInBounds(minLat, maxLat, minLng, maxLng);
    }

    @GetMapping("/trains/{trainNumber}/live")
    public LiveTrainPositionDTO getSingleTrainLive(@PathVariable("trainNumber") String trainNumber) {
        rapidApiService.syncLiveStatusIfNeeded(trainNumber);
        return radarService.getSingleTrainLivePosition(trainNumber);
    }

    @PostMapping("/trains/{trainNumber}/delay")
    public LiveTrainPositionDTO setTrainLiveDelay(
            @PathVariable("trainNumber") String trainNumber, @RequestParam("minutes") int minutes) {
        radarService.updateTrainDelay(trainNumber, minutes);
        return radarService.getSingleTrainLivePosition(trainNumber);
    }

    @PostMapping("/trains/{trainNumber}/ping")
    public PingResponseDTO receiveOnboardPing(
            @PathVariable("trainNumber") String trainNumber, @RequestParam("sessionId") String sessionId,
            @RequestParam("lat") double lat, @RequestParam("lng") double lng,
            @RequestParam(value = "speed", defaultValue = "0") double speedKmph,
            @RequestParam(value = "spot", defaultValue = "false") boolean isSpot) {
        boolean accepted = crowdGpsService.submitPassengerPing(trainNumber, sessionId, lat, lng, speedKmph, isSpot);
        if (!accepted) {
            return new PingResponseDTO(false, "GPS location is not on this train's track corridor (> 5 km away).", null);
        }
        return new PingResponseDTO(true, "On-board GPS accepted", radarService.getSingleTrainLivePosition(trainNumber));
    }

    @PostMapping("/trains/{trainNo}/cancel")
    public Map<String, Object> toggleCancelled(@PathVariable String trainNo, @RequestParam(defaultValue = "true") boolean cancelled) {
        radarService.setTrainCancelledToday(trainNo, cancelled);
        return Map.of("trainNumber", trainNo, "cancelled", cancelled);
    }

    @GetMapping("/radar/overtakes")
    public java.util.List<LiveRadarService.OvertakeEvent> getRecentOvertakes() {
        return radarService.getRecentOvertakes();
    }

    @GetMapping("/trains/search")
    public java.util.List<java.util.Map<String, Object>> searchTrains(@RequestParam String q) {
        return radarService.searchTrainsByQuery(q);
    }
}