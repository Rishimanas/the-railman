package com.railradar.service;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class RapidApiLiveService {

    private final LiveRadarService radarService;
    private final Map<String, Long> lastFetchedEpoch = new ConcurrentHashMap<>();
    private static final long CACHE_TTL_SECONDS = 300; // 5 mins cache

    public RapidApiLiveService(LiveRadarService radarService) {
        this.radarService = radarService;
    }

    public void syncLiveStatusIfNeeded(String trainNumber) {
        long now = Instant.now().getEpochSecond();
        Long last = lastFetchedEpoch.get(trainNumber);
        if (last != null && (now - last) < CACHE_TTL_SECONDS) {
            return;
        }

        Integer detectedDelay = fetchFreeLiveDelayMinutes(trainNumber);
        if (detectedDelay != null) {
            radarService.updateTrainDelay(trainNumber, detectedDelay);
            lastFetchedEpoch.put(trainNumber, now);
            System.out.println("[FREE LIVE SYNC] Train " + trainNumber + " -> Delay: " + detectedDelay + " mins");
        }
    }

    private Integer fetchFreeLiveDelayMinutes(String trainNumber) {
        // Source 1: RailRadar public status page (embedded JSON / HTML text)
        Integer delay = parseFromUrl("https://railradar.in/train-status/" + trainNumber);
        if (delay != null) return delay;

        // Source 2: RunningStatus public fallback
        delay = parseFromUrl("https://runningstatus.in/status/" + trainNumber + "-today");
        return delay;
    }

    private Integer parseFromUrl(String url) {
        try {
            Document doc = Jsoup.connect(url)
                    .userAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/128.0.0.0 Safari/537.36")
                    .timeout(4500)
                    .get();

            String html = doc.html();

            // Check JSON delay field if embedded (e.g., "delayMinutes":67 or "delay":67)
            Matcher jsonDelay = Pattern.compile("\"(?:delayMinutes|delay|lateMins)\"\\s*:\\s*(\\d+)").matcher(html);
            if (jsonDelay.find()) {
                return Integer.parseInt(jsonDelay.group(1));
            }

            String text = doc.text().toUpperCase();

            // Pattern: "1H 7M LATE" or "2 HRS 15 MINS LATE"
            Matcher hrMin = Pattern.compile("(\\d+)\\s*(?:H|HR|HRS)\\s*(\\d+)\\s*(?:M|MIN|MINS)\\s*LATE").matcher(text);
            if (hrMin.find()) {
                return Integer.parseInt(hrMin.group(1)) * 60 + Integer.parseInt(hrMin.group(2));
            }

            // Pattern: "45M LATE" or "45 MINS LATE" or "Late by 45 mins"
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