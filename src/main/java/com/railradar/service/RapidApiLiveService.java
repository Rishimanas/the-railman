package com.railradar.service;

import com.railradar.model.TrainSchedule;
import com.railradar.repository.StationRepository;
import com.railradar.repository.TrainScheduleRepository;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class RapidApiLiveService {

    private final LiveRadarService radarService;
    private final TrainScheduleRepository scheduleRepo;
    private final StationRepository stationRepo;
    private final Map<String, Long> lastFetchedEpoch = new ConcurrentHashMap<>();
    private static final long CACHE_TTL_SECONDS = 300;

    public RapidApiLiveService(LiveRadarService radarService,
                               TrainScheduleRepository scheduleRepo,
                               StationRepository stationRepo) {
        this.radarService = radarService;
        this.scheduleRepo = scheduleRepo;
        this.stationRepo = stationRepo;
    }

    public void syncLiveStatusIfNeeded(String trainNumber) {
        String cleanNo = trainNumber.trim();
        // If train is a newly introduced 2026 train not in base dataset, fetch & cache its 2026 route
        if (scheduleRepo.findByTrainNumberOrderByStopSequenceAsc(cleanNo).isEmpty()) {
            fetchAndCache2026Schedule(cleanNo);
        }

        long now = Instant.now().getEpochSecond();
        Long last = lastFetchedEpoch.get(cleanNo);
        if (last != null && (now - last) < CACHE_TTL_SECONDS) {
            return;
        }

        Integer detectedDelay = fetchFreeLiveDelayMinutes(cleanNo);
        if (detectedDelay != null) {
            radarService.updateTrainDelay(cleanNo, detectedDelay);
            lastFetchedEpoch.put(cleanNo, now);
            System.out.println("[FREE LIVE SYNC] Train " + cleanNo + " -> Delay: " + detectedDelay + " mins");
        }
    }

    private void fetchAndCache2026Schedule(String trainNumber) {
        try {
            Document doc = Jsoup.connect("https://runningstatus.in/status/" + trainNumber + "-today")
                    .userAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/128.0.0.0 Safari/537.36")
                    .timeout(6000)
                    .get();

            String title = doc.title().replaceAll("(?i)\\s*Live Train Running Status.*", "").trim();
            if (title.isEmpty()) title = "Train " + trainNumber + " (2026)";

            Elements rows = doc.select("table tr");
            List<TrainSchedule> discovered = new ArrayList<>();
            int seq = 1;
            int currentDay = 1;
            String prevTime = "00:00";

            for (Element tr : rows) {
                Elements tds = tr.select("td");
                if (tds.size() < 3) continue;

                String rowText = tr.text();
                Matcher codeMatcher = Pattern.compile("\\(([A-Z]{2,5})\\)").matcher(rowText);
                if (!codeMatcher.find()) continue;

                String stCode = codeMatcher.group(1);
                if (stationRepo.findById(stCode).isEmpty()) continue;

                Matcher timeMatcher = Pattern.compile("\\b(\\d{2}:\\d{2})\\b").matcher(rowText);
                List<String> times = new ArrayList<>();
                while (timeMatcher.find()) {
                    times.add(timeMatcher.group(1));
                }
                if (times.isEmpty()) continue;

                String arr = times.get(0) + ":00";
                String dep = (times.size() > 1 ? times.get(1) : times.get(0)) + ":00";

                if (times.get(0).compareTo(prevTime) < 0 && seq > 1) {
                    currentDay++;
                }
                prevTime = times.get(0);

                TrainSchedule ts = new TrainSchedule();
                ts.setTrainNumber(trainNumber);
                ts.setTrainName(title);
                ts.setStationCode(stCode);
                ts.setArrivalTime(seq == 1 ? "None" : arr);
                ts.setDepartureTime(dep);
                ts.setDayCount(currentDay);
                ts.setStopSequence(seq++);
                discovered.add(ts);
            }

            if (discovered.size() >= 2) {
                scheduleRepo.saveAll(discovered);
                System.out.println("[2026 AUTO-DISCOVERY] Saved " + discovered.size() + " stops for new train " + trainNumber);
            }
        } catch (Exception e) {
            System.out.println("[2026 AUTO-DISCOVERY] Could not fetch route for " + trainNumber + ": " + e.getMessage());
        }
    }

    private Integer fetchFreeLiveDelayMinutes(String trainNumber) {
        Integer delay = parseFromUrl("https://railradar.in/train-status/" + trainNumber);
        if (delay != null) return delay;
        return parseFromUrl("https://runningstatus.in/status/" + trainNumber + "-today");
    }

    private Integer parseFromUrl(String url) {
        try {
            Document doc = Jsoup.connect(url)
                    .userAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/128.0.0.0 Safari/537.36")
                    .timeout(4500)
                    .get();

            String html = doc.html();
            Matcher jsonDelay = Pattern.compile("\"(?:delayMinutes|delay|lateMins)\"\\s*:\\s*(\\d+)").matcher(html);
            if (jsonDelay.find()) {
                return Integer.parseInt(jsonDelay.group(1));
            }

            String text = doc.text().toUpperCase();
            Matcher hrMin = Pattern.compile("(\\d+)\\s*(?:H|HR|HRS)\\s*(\\d+)\\s*(?:M|MIN|MINS)\\s*LATE").matcher(text);
            if (hrMin.find()) {
                return Integer.parseInt(hrMin.group(1)) * 60 + Integer.parseInt(hrMin.group(2));
            }

            Matcher onlyMin = Pattern.compile("(?:LATE BY\\s*)?(\\d+)\\s*(?:M|MIN|MINS)\\s*(?:LATE)?").matcher(text);
            if (onlyMin.find()) {
                int m = Integer.parseInt(onlyMin.group(1));
                if (m > 0 && m < 1440) return m;
            }

            if (text.contains("ON TIME") || text.contains("RIGHT TIME")) {
                return 0;
            }
        } catch (Exception ignored) {
        }
        return null;
    }
}