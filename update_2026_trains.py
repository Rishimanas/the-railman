import json, time, urllib.request, http.cookiejar

cj = http.cookiejar.CookieJar()
opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cj))
opener.addheaders = [
    ("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"),
    ("Referer", "https://erail.in/"),
    ("Accept", "*/*")
]

# 1. Initialize session cookie
opener.open("https://erail.in/", timeout=10).read()

NEW_2026_TRAINS = [
    "20835", "20836", # Rourkela - Puri Vande Bharat Express
    "22895", "22896", # Howrah - Puri Vande Bharat Express
    "20897", "20898", # Howrah - Ranchi Vande Bharat
    "22301", "22302", # Howrah - New Jalpaiguri Vande Bharat
    "20610", "20609", # Tiruchchirappalli - New Jalpaiguri Amrit Bharat
    "13433", "13434", # SMVT Bengaluru - Malda Town Amrit Bharat
    "15557", "15558", # Darbhanga - Anand Vihar Amrit Bharat
    "27575", "27576", # Howrah - Kamakhya Vande Bharat Sleeper
    "18045", "18046", # East Coast Express (2026)
    "12821", "12822", # Dhauli Express (2026)
    "17015", "17016", # Visakha Express (2026)
]

with open("data/schedules.json", "r", encoding="utf-8") as f:
    schedules = json.load(f)

max_id = max((row.get("id", 0) for row in schedules), default=600000)
synced_trains = set()
new_rows = []

for tno in NEW_2026_TRAINS:
    try:
        raw1 = opener.open(f"https://erail.in/rail/getTrains.aspx?TrainNo={tno}&DataSource=0&Language=0&Cache=true", timeout=10).read().decode("utf-8", errors="ignore")
        parts = raw1.split("~")
        if len(parts) < 3 or not parts[1].isdigit():
            print(f"Not found ({tno}): {raw1[:80]}")
            continue
        train_id = parts[1]
        train_name = parts[2].strip()

        raw2 = opener.open(f"https://erail.in/data.aspx?Action=TRAINROUTE&Data1={train_id}&Data2=0&Cache=true", timeout=10).read().decode("utf-8", errors="ignore")
        added = 0
        for chunk in raw2.split("^"):
            cols = chunk.split("~")
            if len(cols) < 8:
                continue
            code = cols[1].strip()
            st_name = cols[2].strip()
            arr = cols[3].strip()
            dep = cols[4].strip()
            day = int(cols[7]) if cols[7].strip().isdigit() else 1
            if not code or len(code) > 6:
                continue

            max_id += 1
            new_rows.append({
                "id": max_id,
                "train_number": tno,
                "train_name": train_name,
                "station_code": code,
                "station_name": st_name,
                "arrival": "None" if added == 0 or arr in ("", "First", "Source") else f"{arr}:00",
                "departure": "None" if dep in ("", "Last", "Dest") else f"{dep}:00",
                "day": day
            })
            added += 1

        if added >= 2:
            synced_trains.add(tno)
            print(f"Synced {tno} ({train_name}): {added} stops")
        time.sleep(0.4)
    except Exception as e:
        print(f"Error {tno}: {e}")

if synced_trains:
    schedules = [r for r in schedules if r.get("train_number") not in synced_trains] + new_rows
    with open("data/schedules.json", "w", encoding="utf-8") as f:
        json.dump(schedules, f, separators=(",", ":"))
    print(f"Successfully updated {len(synced_trains)} trains in data/schedules.json!")
else:
    print("No trains updated.")