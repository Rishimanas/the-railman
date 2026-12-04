package com.railradar.service;

import com.railradar.model.TrainSchedule;
import com.railradar.repository.TrainScheduleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class TrainDataPatchService {

    private final TrainScheduleRepository scheduleRepo;

    public TrainDataPatchService(TrainScheduleRepository scheduleRepo) {
        this.scheduleRepo = scheduleRepo;
    }

    public Set<String> getSeededTrainNumbers() {
        return Set.of(
            "20835", "20836", "22895", "22896", "20841", "20842",
            "20891", "20892", "27575", "27576", "19021", "19022",
            "12841", "12842", "18045", "18046", "12821", "12822",
            "17015", "17016", "12277", "12278"
        );
    }

    @Transactional
    public void seedVerified2026Trains() {
        Map<String, Object[]> routes = new LinkedHashMap<>();

        routes.put("20835", new Object[]{"ROURKELA - PURI VANDE BHARAT EXP", List.of(
            new String[]{"ROU", "None", "05:00:00", "1"},
            new String[]{"JSG", "06:13:00", "06:15:00", "1"},
            new String[]{"SBP", "07:05:00", "07:07:00", "1"},
            new String[]{"ANGL", "08:50:00", "08:52:00", "1"},
            new String[]{"CTC", "10:15:00", "10:17:00", "1"},
            new String[]{"BBS", "10:45:00", "10:50:00", "1"},
            new String[]{"KUR", "11:10:00", "11:12:00", "1"},
            new String[]{"PURI", "12:15:00", "None", "1"}
        )});
        routes.put("20836", new Object[]{"PURI - ROURKELA VANDE BHARAT EXP", List.of(
            new String[]{"PURI", "None", "14:30:00", "1"},
            new String[]{"KUR", "15:12:00", "15:14:00", "1"},
            new String[]{"BBS", "15:35:00", "15:40:00", "1"},
            new String[]{"CTC", "16:05:00", "16:07:00", "1"},
            new String[]{"ANGL", "17:28:00", "17:30:00", "1"},
            new String[]{"SBP", "19:13:00", "19:15:00", "1"},
            new String[]{"JSG", "20:05:00", "20:07:00", "1"},
            new String[]{"ROU", "21:45:00", "None", "1"}
        )});
        routes.put("22895", new Object[]{"HOWRAH - PURI VANDE BHARAT EXP", List.of(
            new String[]{"HWH", "None", "06:10:00", "1"},
            new String[]{"KGP", "07:38:00", "07:40:00", "1"},
            new String[]{"BLS", "09:03:00", "09:05:00", "1"},
            new String[]{"BHC", "09:40:00", "09:42:00", "1"},
            new String[]{"JJKR", "10:07:00", "10:09:00", "1"},
            new String[]{"CTC", "10:50:00", "10:52:00", "1"},
            new String[]{"BBS", "11:20:00", "11:24:00", "1"},
            new String[]{"KUR", "11:42:00", "11:44:00", "1"},
            new String[]{"PURI", "12:35:00", "None", "1"}
        )});
        routes.put("22896", new Object[]{"PURI - HOWRAH VANDE BHARAT EXP", List.of(
            new String[]{"PURI", "None", "13:50:00", "1"},
            new String[]{"KUR", "14:28:00", "14:30:00", "1"},
            new String[]{"BBS", "14:50:00", "14:54:00", "1"},
            new String[]{"CTC", "15:20:00", "15:22:00", "1"},
            new String[]{"JJKR", "16:03:00", "16:05:00", "1"},
            new String[]{"BHC", "16:33:00", "16:35:00", "1"},
            new String[]{"BLS", "17:13:00", "17:15:00", "1"},
            new String[]{"KGP", "18:40:00", "18:42:00", "1"},
            new String[]{"HWH", "20:30:00", "None", "1"}
        )});
        routes.put("20841", new Object[]{"BHUBANESWAR - VISAKHAPATNAM VANDE BHARAT EXP", List.of(
            new String[]{"BBS", "None", "05:15:00", "1"},
            new String[]{"KUR", "05:33:00", "05:35:00", "1"},
            new String[]{"BALU", "06:15:00", "06:17:00", "1"},
            new String[]{"BAM", "07:02:00", "07:04:00", "1"},
            new String[]{"PSA", "07:55:00", "07:57:00", "1"},
            new String[]{"CHE", "08:43:00", "08:45:00", "1"},
            new String[]{"VZM", "09:35:00", "09:37:00", "1"},
            new String[]{"VSKP", "11:00:00", "None", "1"}
        )});
        routes.put("20842", new Object[]{"VISAKHAPATNAM - BHUBANESWAR VANDE BHARAT EXP", List.of(
            new String[]{"VSKP", "None", "15:30:00", "1"},
            new String[]{"VZM", "16:15:00", "16:17:00", "1"},
            new String[]{"CHE", "17:05:00", "17:07:00", "1"},
            new String[]{"PSA", "17:58:00", "18:00:00", "1"},
            new String[]{"BAM", "18:52:00", "18:54:00", "1"},
            new String[]{"BALU", "19:38:00", "19:40:00", "1"},
            new String[]{"KUR", "20:25:00", "20:27:00", "1"},
            new String[]{"BBS", "21:15:00", "None", "1"}
        )});
        routes.put("20891", new Object[]{"TATANAGAR - BRAHMAPUR VANDE BHARAT EXP", List.of(
            new String[]{"TATA", "None", "14:50:00", "1"},
            new String[]{"CBSA", "15:48:00", "15:50:00", "1"},
            new String[]{"KDJR", "17:43:00", "17:45:00", "1"},
            new String[]{"CTC", "20:10:00", "20:12:00", "1"},
            new String[]{"BBS", "20:42:00", "20:47:00", "1"},
            new String[]{"KUR", "21:10:00", "21:12:00", "1"},
            new String[]{"BALU", "22:03:00", "22:05:00", "1"},
            new String[]{"BAM", "23:55:00", "None", "1"}
        )});
        routes.put("20892", new Object[]{"BRAHMAPUR - TATANAGAR VANDE BHARAT EXP", List.of(
            new String[]{"BAM", "None", "05:15:00", "1"},
            new String[]{"BALU", "06:08:00", "06:10:00", "1"},
            new String[]{"KUR", "07:03:00", "07:05:00", "1"},
            new String[]{"BBS", "07:25:00", "07:30:00", "1"},
            new String[]{"CTC", "07:58:00", "08:00:00", "1"},
            new String[]{"KDJR", "10:28:00", "10:30:00", "1"},
            new String[]{"CBSA", "12:25:00", "12:27:00", "1"},
            new String[]{"TATA", "13:55:00", "None", "1"}
        )});
        routes.put("27575", new Object[]{"HOWRAH - KAMAKHYA VANDE BHARAT SLEEPER", List.of(
            new String[]{"HWH", "None", "18:20:00", "1"},
            new String[]{"BWN", "19:22:00", "19:24:00", "1"},
            new String[]{"BHP", "20:15:00", "20:17:00", "1"},
            new String[]{"RPH", "21:05:00", "21:07:00", "1"},
            new String[]{"MLDT", "23:15:00", "23:25:00", "1"},
            new String[]{"NJP", "02:30:00", "02:40:00", "2"},
            new String[]{"NCB", "04:25:00", "04:27:00", "2"},
            new String[]{"NBQ", "06:10:00", "06:12:00", "2"},
            new String[]{"KYQ", "08:20:00", "None", "2"}
        )});
        routes.put("27576", new Object[]{"KAMAKHYA - HOWRAH VANDE BHARAT SLEEPER", List.of(
            new String[]{"KYQ", "None", "18:15:00", "1"},
            new String[]{"NBQ", "20:18:00", "20:20:00", "1"},
            new String[]{"NCB", "22:05:00", "22:07:00", "1"},
            new String[]{"NJP", "23:55:00", "00:05:00", "2"},
            new String[]{"MLDT", "03:15:00", "03:25:00", "2"},
            new String[]{"RPH", "05:18:00", "05:20:00", "2"},
            new String[]{"BHP", "06:08:00", "06:10:00", "2"},
            new String[]{"BWN", "07:02:00", "07:04:00", "2"},
            new String[]{"HWH", "08:15:00", "None", "2"}
        )});
        routes.put("19021", new Object[]{"UDHNA - BRAHMAPUR AMRIT BHARAT EXP", List.of(
            new String[]{"UDN", "None", "07:10:00", "1"},
            new String[]{"BSL", "12:30:00", "12:35:00", "1"},
            new String[]{"NGP", "18:45:00", "18:50:00", "1"},
            new String[]{"R", "23:30:00", "23:35:00", "1"},
            new String[]{"TIG", "03:10:00", "03:20:00", "2"},
            new String[]{"RGDA", "05:45:00", "05:55:00", "2"},
            new String[]{"VZM", "08:10:00", "08:20:00", "2"},
            new String[]{"PSA", "10:25:00", "10:27:00", "2"},
            new String[]{"BAM", "12:15:00", "None", "2"}
        )});
        routes.put("19022", new Object[]{"BRAHMAPUR - UDHNA AMRIT BHARAT EXP", List.of(
            new String[]{"BAM", "None", "23:45:00", "1"},
            new String[]{"PSA", "00:48:00", "00:50:00", "2"},
            new String[]{"VZM", "02:55:00", "03:05:00", "2"},
            new String[]{"RGDA", "05:15:00", "05:25:00", "2"},
            new String[]{"TIG", "07:50:00", "08:00:00", "2"},
            new String[]{"R", "11:45:00", "11:50:00", "2"},
            new String[]{"NGP", "16:30:00", "16:35:00", "2"},
            new String[]{"BSL", "22:45:00", "22:50:00", "2"},
            new String[]{"UDN", "04:30:00", "None", "3"}
        )});
        routes.put("12841", new Object[]{"COROMANDEL EXPRESS (SHM-MAS)", List.of(
            new String[]{"SHM", "None", "15:20:00", "1"},
            new String[]{"KGP", "16:50:00", "16:55:00", "1"},
            new String[]{"BLS", "18:22:00", "18:24:00", "1"},
            new String[]{"BHC", "19:15:00", "19:17:00", "1"},
            new String[]{"CTC", "20:45:00", "20:50:00", "1"},
            new String[]{"BBS", "21:25:00", "21:30:00", "1"},
            new String[]{"KUR", "21:50:00", "21:55:00", "1"},
            new String[]{"BAM", "23:35:00", "23:40:00", "1"},
            new String[]{"VSKP", "04:00:00", "04:20:00", "2"},
            new String[]{"BZA", "09:40:00", "09:50:00", "2"},
            new String[]{"MAS", "16:50:00", "None", "2"}
        )});
        routes.put("12842", new Object[]{"COROMANDEL EXPRESS (MAS-SHM)", List.of(
            new String[]{"MAS", "None", "07:00:00", "1"},
            new String[]{"BZA", "13:05:00", "13:15:00", "1"},
            new String[]{"VSKP", "18:55:00", "19:15:00", "1"},
            new String[]{"BAM", "23:25:00", "23:30:00", "1"},
            new String[]{"KUR", "01:25:00", "01:30:00", "2"},
            new String[]{"BBS", "01:55:00", "02:00:00", "2"},
            new String[]{"CTC", "02:32:00", "02:37:00", "2"},
            new String[]{"BHC", "04:10:00", "04:12:00", "2"},
            new String[]{"BLS", "05:05:00", "05:07:00", "2"},
            new String[]{"KGP", "06:45:00", "06:50:00", "2"},
            new String[]{"SHM", "09:05:00", "None", "2"}
        )});
        routes.put("18045", new Object[]{"EAST COAST EXPRESS (SHM-CHZ)", List.of(
            new String[]{"SHM", "None", "11:25:00", "1"},
            new String[]{"KGP", "13:10:00", "13:15:00", "1"},
            new String[]{"BLS", "14:55:00", "15:00:00", "1"},
            new String[]{"BHC", "15:58:00", "16:00:00", "1"},
            new String[]{"CTC", "17:45:00", "17:50:00", "1"},
            new String[]{"BBS", "18:25:00", "18:30:00", "1"},
            new String[]{"KUR", "18:55:00", "19:00:00", "1"},
            new String[]{"BAM", "20:55:00", "21:00:00", "1"},
            new String[]{"VSKP", "02:00:00", "02:20:00", "2"},
            new String[]{"BZA", "08:50:00", "09:00:00", "2"},
            new String[]{"CHZ", "15:40:00", "None", "2"}
        )});
        routes.put("18046", new Object[]{"EAST COAST EXPRESS (CHZ-SHM)", List.of(
            new String[]{"CHZ", "None", "08:40:00", "1"},
            new String[]{"BZA", "14:40:00", "14:50:00", "1"},
            new String[]{"VSKP", "21:30:00", "21:50:00", "1"},
            new String[]{"BAM", "02:20:00", "02:25:00", "2"},
            new String[]{"KUR", "04:20:00", "04:25:00", "2"},
            new String[]{"BBS", "04:50:00", "04:55:00", "2"},
            new String[]{"CTC", "05:30:00", "05:35:00", "2"},
            new String[]{"BHC", "07:20:00", "07:22:00", "2"},
            new String[]{"BLS", "08:20:00", "08:25:00", "2"},
            new String[]{"KGP", "10:15:00", "10:20:00", "2"},
            new String[]{"SHM", "12:35:00", "None", "2"}
        )});
        routes.put("12821", new Object[]{"DHAULI EXPRESS (SHM-PURI)", List.of(
            new String[]{"SHM", "None", "09:10:00", "1"},
            new String[]{"KGP", "10:50:00", "10:55:00", "1"},
            new String[]{"BLS", "12:25:00", "12:27:00", "1"},
            new String[]{"BHC", "13:18:00", "13:20:00", "1"},
            new String[]{"JJKR", "13:52:00", "13:54:00", "1"},
            new String[]{"CTC", "14:50:00", "14:55:00", "1"},
            new String[]{"BBS", "15:30:00", "15:35:00", "1"},
            new String[]{"KUR", "15:55:00", "16:00:00", "1"},
            new String[]{"PURI", "17:05:00", "None", "1"}
        )});
        routes.put("12822", new Object[]{"DHAULI EXPRESS (PURI-SHM)", List.of(
            new String[]{"PURI", "None", "10:25:00", "1"},
            new String[]{"KUR", "11:10:00", "11:15:00", "1"},
            new String[]{"BBS", "11:35:00", "11:40:00", "1"},
            new String[]{"CTC", "12:12:00", "12:17:00", "1"},
            new String[]{"JJKR", "13:08:00", "13:10:00", "1"},
            new String[]{"BHC", "13:48:00", "13:50:00", "1"},
            new String[]{"BLS", "14:40:00", "14:42:00", "1"},
            new String[]{"KGP", "16:25:00", "16:30:00", "1"},
            new String[]{"SHM", "18:30:00", "None", "1"}
        )});
        routes.put("17015", new Object[]{"VISAKHA EXPRESS (BBS-SC)", List.of(
            new String[]{"BBS", "None", "08:45:00", "1"},
            new String[]{"KUR", "09:10:00", "09:15:00", "1"},
            new String[]{"BALU", "10:12:00", "10:14:00", "1"},
            new String[]{"BAM", "11:15:00", "11:20:00", "1"},
            new String[]{"PSA", "12:28:00", "12:30:00", "1"},
            new String[]{"VZM", "14:25:00", "14:30:00", "1"},
            new String[]{"VSKP", "15:40:00", "16:00:00", "1"},
            new String[]{"BZA", "22:15:00", "22:25:00", "1"},
            new String[]{"SC", "07:30:00", "None", "2"}
        )});
        routes.put("17016", new Object[]{"VISAKHA EXPRESS (SC-BBS)", List.of(
            new String[]{"SC", "None", "16:50:00", "1"},
            new String[]{"BZA", "23:20:00", "23:30:00", "1"},
            new String[]{"VSKP", "06:15:00", "06:35:00", "2"},
            new String[]{"VZM", "07:35:00", "07:40:00", "2"},
            new String[]{"PSA", "09:40:00", "09:42:00", "2"},
            new String[]{"BAM", "10:50:00", "10:55:00", "2"},
            new String[]{"BALU", "11:52:00", "11:54:00", "2"},
            new String[]{"KUR", "13:05:00", "13:10:00", "2"},
            new String[]{"BBS", "13:55:00", "None", "2"}
        )});
        routes.put("12277", new Object[]{"HOWRAH - PURI SHATABDI EXPRESS", List.of(
            new String[]{"HWH", "None", "14:15:00", "1"},
            new String[]{"KGP", "15:48:00", "15:50:00", "1"},
            new String[]{"BLS", "17:13:00", "17:15:00", "1"},
            new String[]{"BHC", "17:58:00", "18:00:00", "1"},
            new String[]{"JJKR", "18:28:00", "18:30:00", "1"},
            new String[]{"CTC", "19:18:00", "19:20:00", "1"},
            new String[]{"BBS", "19:50:00", "19:55:00", "1"},
            new String[]{"KUR", "20:15:00", "20:17:00", "1"},
            new String[]{"PURI", "21:10:00", "None", "1"}
        )});
        routes.put("12278", new Object[]{"PURI - HOWRAH SHATABDI EXPRESS", List.of(
            new String[]{"PURI", "None", "05:45:00", "1"},
            new String[]{"KUR", "06:23:00", "06:25:00", "1"},
            new String[]{"BBS", "06:45:00", "06:50:00", "1"},
            new String[]{"CTC", "07:18:00", "07:20:00", "1"},
            new String[]{"JJKR", "08:08:00", "08:10:00", "1"},
            new String[]{"BHC", "08:38:00", "08:40:00", "1"},
            new String[]{"BLS", "09:20:00", "09:22:00", "1"},
            new String[]{"KGP", "10:50:00", "10:52:00", "1"},
            new String[]{"HWH", "12:40:00", "None", "1"}
        )});

        int seededCount = 0;
        for (Map.Entry<String, Object[]> entry : routes.entrySet()) {
            String tNo = entry.getKey();
            if (!scheduleRepo.findByTrainNumberOrderByStopSequenceAsc(tNo).isEmpty()) continue;

            String tName = (String) entry.getValue()[0];
            @SuppressWarnings("unchecked")
            List<String[]> stops = (List<String[]>) entry.getValue()[1];

            List<TrainSchedule> batch = new ArrayList<>();
            int seq = 1;
            for (String[] s : stops) {
                TrainSchedule ts = new TrainSchedule();
                ts.setTrainNumber(tNo);
                ts.setTrainName(tName);
                ts.setStationCode(s[0]);
                ts.setArrivalTime(s[1]);
                ts.setDepartureTime(s[2]);
                ts.setDayCount(Integer.parseInt(s[3]));
                ts.setStopSequence(seq++);
                batch.add(ts);
            }
            scheduleRepo.saveAll(batch);
            seededCount++;
        }
        System.out.println("Seeded " + seededCount + " verified 2026 Indian Railways TAG routes!");
    }

    @Transactional
    public void patchLegacyTrains() {
        Map<String, String[]> corrections = Map.ofEntries(
            Map.entry("18645", new String[]{"18045", "East Coast Express (SHM-CHZ)"}),
            Map.entry("18646", new String[]{"18046", "East Coast Express (CHZ-SHM)"})
        );

        int updatedTrains = 0;
        for (Map.Entry<String, String[]> entry : corrections.entrySet()) {
            String oldNo = entry.getKey();
            String newNo = entry.getValue()[0];
            String newName = entry.getValue()[1];

            List<TrainSchedule> rows = scheduleRepo.findByTrainNumberOrderByStopSequenceAsc(oldNo);
            if (!rows.isEmpty()) {
                for (TrainSchedule row : rows) {
                    row.setTrainNumber(newNo);
                    row.setTrainName(newName);
                }
                scheduleRepo.saveAll(rows);
                updatedTrains++;
            }
        }
        System.out.println("Applied 2026 Train Number & Name Corrections to " + updatedTrains + " trains!");
    }
}