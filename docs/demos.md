# Demos: how mission control and CCSDS work

Six short demos against SIT, <https://yamcs-sit.home.dafydd-winfield.uk> (home LAN or Tailscale). Each has the steps
in the Yamcs web UI and the same thing through the HTTP API, so it can be shown either way or scripted.

```bash
B=https://yamcs-sit.home.dafydd-winfield.uk/api   # used by every curl below
```

What's running: the **simulator** replays a recorded day of a small satellite's telemetry, one CCSDS packet a second,
to Yamcs over UDP 10015, and accepts commands on UDP 10025. **Yamcs** decodes the packets with the mission database
(`yamcs-server/src/main/yamcs/mdb/xtce.xml`, XTCE), checks limits, archives everything, and sends commands.

## 1. Follow a telemetry packet

**Shows:** a CCSDS space packet on the wire, and how the mission database turns bytes into named values.

UI: *Telemetry → Packets*, open a packet: the raw hex, and the parameters decoded from it. Then *Telemetry →
Parameters → Height*.

```bash
curl -s "$B/archive/myproject/packets?limit=1" | python3 -c '
import sys, json, base64; p = json.load(sys.stdin)["packet"][0]
print(p["id"]["name"], p["size"], "bytes"); print(base64.b64decode(p["packet"]).hex())'
python3 tools/ccsds_header.py 0064c5e90074      # the first 6 bytes of what that printed
```

Every packet starts with the 6-byte **primary header**:

```text
0064 c5e9 0074
│    │    └─ data length - 1: 116 → 117 bytes follow (6 + 117 = 123)
│    └────── sequence flags 11 (standalone) + sequence count 1513 (14 bits, wraps at 16383)
└─────────── version 0, type 0 = telemetry, no secondary header, APID 100 (11 bits: which source)
```

The XTCE containers decide what the bytes mean, in layers: `CCSDSPacket` reads the header, `TelemetryPacket` applies
to version 0 telemetry, and `Spacecraft` applies when the **APID** is 100 with no secondary header, and lists the
fields after the header (`EpochUSNO`, `OrbitNumberCumulative`, `ElapsedSeconds`, `Height`, …, the battery voltages)
with their sizes and encodings. Yamcs knows nothing else about the spacecraft: change the XTCE and it reads the same
bytes differently.

## 2. The life of a command

**Shows:** a command built from the database, its CCSDS bytes, and its history.

UI: *Commanding → Send a command → SwitchVoltageOn*, Battery `1`, send. Then *Commanding → Command history*: queued,
released, sent, each with a time.

```bash
curl -s -X POST -H 'Content-Type: application/json' -d '{"args":{"Battery":1}}' \
  "$B/processors/myproject/realtime/commands/myproject/SwitchVoltageOn"
kubectl -n yamcs-lab-sit logs deploy/simulator | tr '\r' '\n' | grep . | tail -1   # Last command: 1065c000...
python3 tools/ccsds_header.py 1065c000000300020001
```

| Bytes | Meaning | From |
|---|---|---|
| `10 65` | type 1 = **telecommand**, APID **101** | `MyProjectPacket` in the XTCE |
| `c0 00` | standalone, sequence count **0**; the next command is `c0 01` | `MyCommandPostprocessor` (our Java code) |
| `00 03` | 4 bytes of data follow | Yamcs, from the size |
| `00 02` | `Packet_ID` 2 = SwitchVoltageOn | the XTCE |
| `00 01` | `Battery` = 1 | your argument |

The command definitions inherit: `CCSDSPacket` (the header) → `MyProjectPacket` (fixes APID 101, adds `Packet_ID`) →
`SwitchVoltageOn` (sets `Packet_ID` 2, adds `Battery`). The sequence count restarts at 0 when Yamcs restarts: it's
kept in memory by the post-processor.

## 3. The ground refuses a bad command

**Shows:** checks that happen before anything is radiated.

* `Battery` only takes 1–3. Try `4`, in the UI or the API: Yamcs refuses it.
  ```bash
  curl -s -X POST -H 'Content-Type: application/json' -d '{"args":{"Battery":4}}' \
    "$B/processors/myproject/realtime/commands/myproject/SwitchVoltageOn"
  # 400: Cannot assign value to Battery: Value 4 is not in the range [1,3]
  ```
* `Reboot` is marked *vital* in the XTCE (Yamcs reports significance `DISTRESS`), so the UI shows its significance
  when you send it. `curl -s "$B/mdb/myproject/commands/myproject/Reboot"` shows it.

## 4. Alarms: a battery charging past its limits

**Shows:** limit checking on live telemetry, alarm levels, acknowledging.

`Battery1_Voltage` and `Battery2_Voltage` have limits in the XTCE: **WATCH** above 9 V, **WARNING** above 10 V,
**CRITICAL** above 11 V. In the recorded data battery 1 charges from 0 to about 11.5 V over roughly an hour, then
drops to 0, so each charge walks up through the levels and clears again (battery 2 charges more slowly and stays
lower).

UI: *Telemetry → Parameters → Battery1_Voltage* (the value changes colour with the level), and *Alarms* while one is
active: acknowledge it, and see it stay in the list until the value is back in limits.

```bash
curl -s "$B/processors/myproject/realtime/parameters/myproject/Battery1_Voltage"   # engValue and monitoringResult
curl -s "$B/processors/myproject/realtime/alarms"                                    # active alarms
```

The limits are a few lines of XTCE (`battery_voltage_t`). Changing them is an ordinary PR: CI tests it, a release is
cut, Renovate updates the deploy repo, and it's live in SIT in about 5 minutes.

## 5. Lost and duplicated telemetry

**Shows:** why packets carry a sequence count.

Our packet pre-processor tracks the count per APID and raises a `SEQ_COUNT_JUMP` event when one is skipped. Restart
the simulator and it starts replaying from the beginning, so the count jumps:

```bash
kubectl -n yamcs-lab-sit rollout restart deploy/simulator
curl -s "$B/archive/myproject/events?limit=5" | python3 -c '
import sys, json; [print(e["generationTime"], e["message"]) for e in json.load(sys.stdin).get("events", [])]'
```

UI: *Events*. A real example from 2026-11-30: during a rollout the old and new simulator both sent for a minute, and
Yamcs saw two interleaved counts on APID 100 (25, 3150, 26, 3151, …), a warning for every packet. Two sources on one
APID is exactly what the count exposes. (The simulator now uses a Recreate rollout, so it can't happen there again.)

## 6. The archive: plots and replay

**Shows:** everything received is kept, and can be looked at again as if it were live.

UI: *Telemetry → Parameters → Height*, chart, pick the last few hours; or the archive overview to see the packets
received over time and replay a stretch of them.

```bash
curl -s "$B/archive/myproject/parameters/myproject/Height/samples?start=$(date -u -v-3H +%FT%TZ)&count=12"   # macOS date
```

The archive is RocksDB in the pod's 5 GiB Longhorn volume (`/yamcs/data`), so it survives restarts.

## Ideas for next demos

* **Command verification:** have the simulator send an acknowledgement packet, so a command goes on to *completed*
  as on a real spacecraft (XTCE `CommandVerifier`).
* **Scripting:** the [Yamcs Python client](https://docs.yamcs.org/python-yamcs-client/) to subscribe to telemetry and
  send commands from a notebook.
* **Transfer frames, PUS services, CFDP file transfer:** Yamcs supports them; its own repo has examples.
