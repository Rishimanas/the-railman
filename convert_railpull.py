import csv, json, os, glob

trains_path = r"D:\railpull\data\out\trains.csv"
stops_path = r"D:\railpull\data\out\stops.csv"
raw_dir = r"D:\railpull\data\raw\schedules"
out_path = r"D:\rail-radar-backend\data\schedules.json"

DAY_NAMES = ["MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"]
DAY_ALIASES = {
    "0": "SUN", "1": "MON", "2": "TUE", "3": "WED", "4": "THU", "5": "FRI", "6": "SAT", "7": "SUN",
    "SUN": "SUN", "SUNDAY": "SUN", "SU": "SUN",
    "MON": "MON", "MONDAY": "MON", "MO": "MON", "M": "MON",
    "TUE": "TUE", "TUESDAY": "TUE", "TU": "TUE",
    "WED": "WED", "WEDNESDAY": "WED", "WE": "WED", "W": "WED",
    "THU": "THU", "THURSDAY": "THU", "TH": "THU", "THUR": "THU",
    "FRI": "FRI", "FRIDAY": "FRI", "FR": "FRI", "F": "FRI",
    "SAT": "SAT", "SATURDAY": "SAT", "SA": "SAT"
}

def extract_days_recursive(obj):
    if obj is None:
        return None
    if isinstance(obj, dict):
        # Check boolean/flag map like {"mon": true, "tue": false...} or {"M": 1, "T": 0...}
        day_hits = []
        matched_keys = 0
        for k, v in obj.items():
            ku = str(k).strip().upper()
            if ku in DAY_ALIASES and ku not in ("0","1","2","3","4","5","6","7","M","W","F"):
                matched_keys += 1
                if str(v).strip().upper() in ("1", "Y", "TRUE", "YES", "T"):
                    d = DAY_ALIASES[ku]
                    if d not in day_hits:
                        day_hits.append(d)
        if matched_keys >= 5:
            return ",".join(day_hits) if day_hits else None

        # Check prioritized keys
        for key in ("runsOn", "runs_on", "runningDays", "running_days", "daysOfRun", "runDays", "days", "frequency", "scheduleDays"):
            if key in obj and obj[key]:
                res = extract_days_recursive(obj[key])
                if res:
                    return res
        for k, v in obj.items():
            if str(k).lower() not in ("stations", "stops", "route", "schedule", "trainname", "name"):
                res = extract_days_recursive(v)
                if res:
                    return res
    elif isinstance(obj, list):
        if len(obj) == 7 and all(str(x).strip().upper() in ("0","1","Y","N","TRUE","FALSE") for x in obj):
            active = [DAY_NAMES[i] for i, x in enumerate(obj) if str(x).strip().upper() in ("1","Y","TRUE")]
            return ",".join(active) if active else None
        found = []
        for item in obj:
            iu = str(item).strip().upper()
            if iu in DAY_ALIASES and iu not in ("0","1","2","3","4","5","6","7"):
                d = DAY_ALIASES[iu]
                if d not in found:
                    found.append(d)
        if found:
            return ",".join(found)
    else:
        s = str(obj).strip().upper()
        if s in ("DAILY", "ALL", "1111111", "YYYYYYY", "MTWTFSS"):
            return "MON,TUE,WED,THU,FRI,SAT,SUN"
        if len(s) == 7 and all(c in "01YNTF" for c in s):
            active = [DAY_NAMES[i] for i, c in enumerate(s) if c in ("1", "Y", "T")]
            return ",".join(active) if active else None
        tokens = [t.strip() for t in s.replace("|", ",").replace("/", ",").replace(" ", ",").split(",") if t.strip()]
        found = []
        for t in tokens:
            if t in DAY_ALIASES and t not in ("0","1","2","3","4","5","6","7","M","W","F"):
                d = DAY_ALIASES[t]
                if d not in found:
                    found.append(d)
        if found:
            return ",".join(found)
    return None

train_names = {}
train_days = {}

if os.path.isdir(raw_dir):
    for fp in glob.glob(os.path.join(raw_dir, "**", "*.json"), recursive=True):
        try:
            with open(fp, "r", encoding="utf-8") as f:
                data = json.load(f)
            num = str(data.get("trainNumber") or data.get("number") or data.get("trainNo") or os.path.splitext(os.path.basename(fp))[0]).strip()
            name = str(data.get("trainName") or data.get("name") or "").strip()
            rd = extract_days_recursive(data)
            if num:
                if name:
                    train_names[num] = name
                if rd:
                    train_days[num] = rd
        except Exception:
            pass

if os.path.exists(trains_path):
    with open(trains_path, "r", encoding="utf-8") as f:
        for row in csv.DictReader(f):
            num = (row.get("number") or row.get("train_number") or row.get("trainNo") or "").strip()
            name = (row.get("name") or row.get("train_name") or "").strip()
            if num:
                if name and num not in train_names:
                    train_names[num] = name
                if num not in train_days:
                    rd = extract_days_recursive(row)
                    if rd:
                        train_days[num] = rd

def fmt_time(val):
    if not val:
        return "None"
    s = str(val).strip()
    if s in ("", "-", "None", "SRC", "DST", "First", "Last"):
        return "None"
    if ":" in s:
        parts = s.split(":")
        return f"{int(parts[0]):02d}:{int(parts[1]):02d}"
    digits = "".join(c for c in s if c.isdigit())
    if not digits:
        return "None"
    digits = digits.zfill(4)
    return f"{int(digits[:-2]):02d}:{int(digits[-2:]):02d}"

schedules = []
with open(stops_path, "r", encoding="utf-8") as f:
    reader = csv.DictReader(f)
    for idx, row in enumerate(reader, start=1):
        tno = (row.get("train") or row.get("train_number") or "").strip()
        scode = (row.get("station_code") or row.get("code") or "").strip().upper()
        sname = (row.get("station_name") or row.get("name") or "").strip()
        arr = fmt_time(row.get("arrival"))
        dep = fmt_time(row.get("departure"))
        day_raw = (row.get("day") or "1").strip()
        if not arr or arr in ("-", "SRC", "First"):
            arr = "None"
        if not dep or dep in ("-", "DST", "Last"):
            dep = "None"
        try:
            day = max(1, int(float(day_raw)))
        except ValueError:
            day = 1

        if tno and scode:
            schedules.append({
                "id": idx,
                "train_number": tno,
                "train_name": train_names.get(tno, f"Train {tno}"),
                "station_code": scode,
                "station_name": sname,
                "arrival": arr,
                "departure": dep,
                "day": day,
                "runs_on": train_days.get(tno, "MON,TUE,WED,THU,FRI,SAT,SUN")
            })

with open(out_path, "w", encoding="utf-8") as f:
    json.dump(schedules, f, separators=(",", ":"))

non_daily = sum(1 for d in train_days.values() if len(d.split(",")) < 7)
print(f"Exported {len(schedules)} stops | {len(train_days)} trains with run-days ({non_daily} non-daily/weekly/tri-weekly trains)!")
for sample in ("16107", "22839", "20839", "12245", "22853"):
    if sample in train_days:
        print(f"  Sample {sample} -> {train_days[sample]}")