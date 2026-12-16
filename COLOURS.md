# BYD DiLink 5 Ambient Lighting (`IAL`) Colour Codes

Reference map for BYD DiLink 5 **Interior Ambient Light (`IAL`)** colour indices (`1–127`), reverse-engineered from `ts-framework.jar` and calibrated on an **AU BYD Sealion 7** (Android 11 / DiLink 5, `ts-framework.jar` 2026-09-21).

---

## Verified DiLink 5 AIDL API

- **Service**: `com.ts.lib.caradapter.body.ICarBodyService` (`"body"` sub-service of `CarAdapterService`)
- **Permissions**: `android.permission.BYDAUTO_BODY_GET`, `android.permission.BYDAUTO_BODY_SET`
- **Read current colour**:
  - `getIalColorFront() : int` → returns `1..127`
  - `getIalColor(int area) : int` → returns `1..127` (`area`: `0` = all, `1` = front, `2` = rear)
- **Set colour**:
  - `setIalColor(int area, int color, int mode) : int` (returns `0` on success; transaction `272` on AU 2609 firmware, looked up dynamically by name via `Codes.get()`)
  - **Working call**: `setIalColor(0, color, 1)` (`area = 0` all zones, `color = 1..127`, `mode = 1` single solid colour)
  - Note: CAN bus readback (`getIalColorFront()`) updates asynchronously (~200–400 ms after the call).

---

## Verified Readings (AU Sealion 7 — All 21 Tested Live)

BYD's IAL wheel runs in **reverse HSV hue order** from Purple (`1`) down through Blue (`12`), Teal (`36`), Green (`58`), Gold/Yellow (`85–86`), Orange/Coral (`99–100`), Red (`104`), Pink/Crimson (`108–110`), followed by white/ice presets (`116–127`).

| IAL Code | Verified Colour | Preset? | Status |
|---:|---|---|---|
| **1** | Lavender / Light Purple | — | ✅ Verified |
| **5** | Purple (Darker Purple) | Driver Preset 2 | ✅ Verified |
| **8** | Indigo / Deep Violet | — | ✅ Verified |
| **12** | Blue (BYD Classic Blue) | Driver Preset 0 | ✅ Verified |
| **22** | Sky Blue / Azure | — | ✅ Verified |
| **30** | Aqua / Cyan-Teal | — | ✅ Verified |
| **36** | Teal / Turquoise | Driver Preset 1 | ✅ Verified |
| **46** | Mint / Seafoam Green | — | ✅ Verified |
| **58** | Emerald / Light Green | Driver Preset 4 | ✅ Verified |
| **68** | Lime / Chartreuse | — | ✅ Verified |
| **85** | Gold / Amber Yellow | Driver Preset 7 | ✅ Verified |
| **86** | Yellow | — | ✅ Verified |
| **99** | Orange / Tangerine | — | ✅ Verified |
| **100** | Coral / Red-Orange | — | ✅ Verified |
| **104** | Red | Driver Preset 6 | ✅ Verified |
| **108** | Pink / Hot Pink | Driver Preset 3 | ✅ Verified |
| **110** | Crimson / Rose Red | — | ✅ Verified |
| **116** | Warm White / Soft Peach | — | ✅ Verified |
| **118** | Pure White | — | ✅ Verified |
| **122** | Cool White / Pale Ice | — | ✅ Verified |
| **127** | Cyan / Light Ice Blue | Driver Preset 5 | ✅ Verified |

---

## Current BYD Pulse / Nag Killer Preset Table (`DriverKeys.IAL_COLOURS` — 16 Presets)

| Preset Index | Name | UI Hex | Verified IAL Code |
|---:|---|---|---:|
| `0` | Blue | `#3E7BFA` | `12` ✅ |
| `1` | Teal | `#1FB5A8` | `36` ✅ |
| `2` | Purple | `#8C6CF2` | `5` ✅ |
| `3` | Pink | `#E35D9C` | `108` ✅ |
| `4` | Emerald | `#22C55E` | `58` ✅ |
| `5` | Cyan | `#06B6D4` | `127` ✅ |
| `6` | Red | `#EF4444` | `104` ✅ |
| `7` | Gold | `#EAB308` | `85` ✅ |
| `8` | Lavender | `#C084FC` | `1` ✅ |
| `9` | Indigo | `#6366F1` | `8` ✅ |
| `10` | Sky Blue | `#38BDF8` | `22` ✅ |
| `11` | Mint | `#4ADE80` | `46` ✅ |
| `12` | Lime | `#A3E635` | `68` ✅ |
| `13` | Orange | `#FB923C` | `99` ✅ |
| `14` | Warm White | `#FFEDD5` | `116` ✅ |
| `15` | Cool White | `#E0F2FE` | `122` ✅ |

---

## How to Calibrate Any New Colour

1. Set the desired colour on the car's built-in **Vehicle Settings → Ambient Lighting** screen.
2. In the BYD Pulse webapp, open **Settings → BYD Pulse → Cluster / Colour Probe**.
3. Read `ICarBodyService.getIalColorFront = <N>` and update the table above!
