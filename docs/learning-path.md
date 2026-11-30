# Learning path: space operations with Yamcs

How a spacecraft is operated from the ground, learned by building it: each task adds one piece to the SIT
environment, shows how it works, and introduces the terms that go with it. The tasks build on the
[demos](demos.md) and run through the same pipeline as the rest of this repo (PR, CI, release, Renovate, Argo CD).

## From spacecraft to screen

```mermaid
flowchart LR
    subgraph SPACE["Space segment"]
        OBSW["On-board software<br/>packets: housekeeping, events, command reports"]
    end
    subgraph LINK["Space link"]
        FRAMES["Transfer frames<br/>virtual channels, error control"]
        RF["Radio<br/>coding, modulation"]
    end
    subgraph GROUND["Ground segment"]
        GS["Ground station<br/>antenna, receiver"]
        MCS["Mission control<br/>Yamcs: decode, check, archive, command"]
        VIS["Displays<br/>web UI, Open MCT, Grafana"]
    end
    OBSW --> FRAMES --> RF --> GS --> MCS --> VIS
    MCS -- "commands" --> GS
```

Where this repo is today: the **mission control** box, fed with **space packets** over UDP by a simulator that
replays a recorded day of a small satellite in low Earth orbit. The tasks below fill in the rest of the chain.

## Already covered

| Concept | Where |
|---|---|
| Space packets, primary header, APID, sequence count | [Demo 1](demos.md#1-follow-a-telemetry-packet), [demo 5](demos.md#5-lost-and-duplicated-telemetry) |
| Mission database (XTCE): containers, parameters, commands | [Demo 1](demos.md#1-follow-a-telemetry-packet), [demo 2](demos.md#2-the-life-of-a-command) |
| Telecommands: arguments, ranges, significance, command history | [Demo 2](demos.md#2-the-life-of-a-command), [demo 3](demos.md#3-the-ground-refuses-a-bad-command) |
| Limit checking and alarm levels | [Demo 4](demos.md#4-alarms-a-battery-charging-past-its-limits) |
| The archive and replay | [Demo 6](demos.md#6-the-archive-plots-and-replay) |

The recorded data has more in it than the demos use yet:

| Parameters | What they are |
|---|---|
| `Latitude`, `Longitude`, `Height` | The ground track. `Height` is 803–824 km, a low Earth orbit (LEO); latitude reaches ±81.5°, so the orbit is inclined about 98.5°: a polar, probably sun-synchronous, orbit |
| `Shadow` | Eclipse: the spacecraft is in Earth's shadow, with no sunlight on the solar panels |
| `Contact_Svalbard`, `Contact_Golbasi_GS` | Whether a ground station (Svalbard, Norway; Gölbaşı, Turkey) can see the spacecraft |
| `Mode_Day`, `Mode_Night`, `Mode_Payload`, `Mode_SBand`, `Mode_XBand`, `Mode_Safe` | Spacecraft modes: payload on, which radio band is in use, safe mode |
| `Sunsensor` | The sun sensor reading (0 to 1600 in the recording) |
| `Battery1_Voltage`, `Battery1_Temp`, `Detector_Temp` | Power and thermal housekeeping |

## Next tasks

Each task: what to do, what it shows, the tools, and when it's done. Roughly in order; tasks 1 to 4 are small and
independent, 5 onwards build on each other.

### 1. See the packets on the wire

* **Do:** capture the UDP traffic between the simulator and Yamcs (`tcpdump` in a debug container on the Yamcs pod),
  open it in **Wireshark**, and decode ports 10015 (telemetry) and 10025 (commands) as CCSDS.
* **Shows:** the same header fields as `tools/ccsds_header.py`, for every packet, with timing between them.
* **Terms:** space packet, primary header, APID, packet type, sequence flags, packet data length.
* **Done when:** a capture shows a telemetry packet and a command, decoded, and the guide has the steps.

### 2. Draw the orbit

* **Do:** plot `Latitude`/`Longitude` on a world map (Grafana's Geomap panel, or Open MCT), with `Shadow` and the
  two `Contact_*` flags as overlays. Compare `Battery1_Voltage` with `Shadow`: does the battery charge only in
  sunlight?
* **Shows:** what an orbit looks like from the ground: the track shifting west each orbit as Earth turns, eclipses,
  and the short windows when a ground station can talk to the spacecraft. A polar station (Svalbard) sees a polar orbit
  on most orbits; a mid-latitude one (Gölbaşı) far fewer.
* **Terms:** ground track, LEO, inclination, polar orbit, eclipse, pass, AOS/LOS (acquisition and loss of signal),
  contact window.
* **Done when:** a map shows a day's ground track with eclipses and contacts marked.

### 3. Mission control displays: Open MCT

* **Do:** deploy NASA's **Open MCT** with its Yamcs plugin (`akhenry/openmct-yamcs`) as a third component in
  `yamcs-lab-deploy`, at its own hostname.
* **Shows:** an operator's view: layouts of live values, plots, alarms, and the time conductor (moving between live
  and historical data) on the same Yamcs data.
* **Terms:** display, telemetry point, real-time vs playback, time conductor.
* **Done when:** a saved layout shows power, thermal and orbit for the replayed spacecraft.

### 4. Operations by script

* **Do:** use the Yamcs Python client (`yamcs-client`) from a notebook: subscribe to parameters, send a command,
  wait for its history to show it sent, check a value.
* **Shows:** how operators automate routine work as procedures: steps, checks, and stop-on-failure.
* **Terms:** procedure, pre-/post-conditions, telecommand verification, automation.
* **Done when:** a notebook in this repo runs a short procedure against SIT.

### 5. A PUS mission

* **Do:** add a second Yamcs instance, `pus`, from Yamcs's `examples/pus` (mission database and configuration), and
  a PUS simulator image built from the `simulator` module of the Yamcs repo at the same version. Smoke tests in the
  same style as today's, and demos for each service.
* **Shows:** ECSS's **Packet Utilisation Standard**, how most European missions structure on-board services:
  * **ST[01] request verification:** every command reports acceptance, start and completion; the example can fail
    at start, fail at completion, or lose a report.
  * **ST[03] housekeeping**, **ST[05] event reporting**, **ST[09] time** (on-board time sent every few seconds),
    **ST[11] time-based scheduling** (commands stored on board to run later), **ST[20] on-board parameters**.
* **Terms:** PUS, service type and subtype (ST[x,y]), secondary header, on-board time (OBT), CUC time code,
  housekeeping report, event report, verification report, time-tagged command.
* **Done when:** SIT has the `pus` instance, and a command shows all three ST[01] reports, including a failed one.

### 6. Transfer frames

* **Do:** move from bare packets to frames, starting from Yamcs's `pus-frames` and `ccsds-frames` examples.
* **Shows:** how packets really travel: inside fixed-size frames, split across **virtual channels** (for example
  real-time and recorded telemetry), with frame counts and error checks; and how on-board time is correlated with
  the time a frame reached the ground.
* **Terms:** TM/TC transfer frame, virtual channel, master channel, frame error control (CRC), idle frames, time
  correlation, COP-1 (command retransmission), USLP. Later: SDLS (link encryption and authentication, Yamcs's
  `ccsds-frames-sdls` example).
* **Done when:** telemetry arrives as frames on two virtual channels, and Yamcs shows per-channel statistics.

### 7. Files to and from the spacecraft: CFDP

* **Do:** add CFDP from Yamcs's `cfdp` examples: upload a file to the simulated spacecraft and download one.
* **Shows:** reliable file transfer over a link that drops data and is only up during passes.
* **Terms:** CFDP, protocol data unit (PDU), acknowledged vs unacknowledged mode, NAK, buckets (Yamcs's file store).
* **Done when:** a file goes up and comes back, and a transfer survives lost packets.

### 8. Real flight software: cFS

* **Do:** run NASA's **core Flight System** (cFS, Apache-2.0) as a spacecraft, talking to Yamcs over UDP
  (`WindhoverLabs/yamcs-cfs` has Yamcs definitions for it).
* **Shows:** genuine flight software: applications, a software bus, and housekeeping and events from the framework
  itself. cFS uses NASA's own packet conventions, not PUS: comparing the two shows what a standard buys.
* **Terms:** flight software, software bus, cFE, app, command code, NOOP command, housekeeping request.
* **Done when:** Yamcs shows cFS housekeeping, and a NOOP command increments its counter.

### 9. Real data from orbit

* **Do:** decode recordings of real satellites with **gr-satellites**, or download frames received by the
  **SatNOGS** ground station network, and feed them to Yamcs. With an RTL-SDR dongle and a simple antenna, receive
  a satellite directly.
* **Shows:** everything above on a real spacecraft: real frames, real noise, passes that start and end.
* **Terms:** downlink, frequency, Doppler shift, SDR, AX.25 (common on amateur satellites), TLE (two-line element
  set, an orbit description used for pass prediction).
* **Done when:** Yamcs shows decoded telemetry from a real satellite.

### 10. A second ground system

* **Do:** run **OpenC3 COSMOS** against the same simulator (it needs noticeably more memory than Yamcs; check the
  workers first).
* **Shows:** which ideas are universal (packets, limits, procedures) and which are one product's choices.
* **Done when:** both systems show the same spacecraft.

## Glossary

| Term | Meaning |
|---|---|
| Space segment / ground segment | The spacecraft / everything on the ground that operates it: stations, networks, mission control |
| TM / TC | Telemetry (spacecraft to ground) / telecommand (ground to spacecraft) |
| CCSDS | Consultative Committee for Space Data Systems: the agencies' body that publishes the data standards used here |
| Space packet | CCSDS's unit of application data: a 6-byte primary header, an optional secondary header, then data |
| APID | Application process identifier: 11 bits in the header saying which source or type a packet is |
| Sequence count | A 14-bit counter per APID; a gap means lost packets |
| Secondary header | Mission-defined bytes after the primary header, typically time (TM) or service and acknowledgement flags (TC, PUS) |
| XTCE | XML Telemetric and Command Exchange: the standard format for a mission database |
| Mission database (MDB) | The description of every packet, parameter, command and limit: what the bytes mean |
| Parameter | One named value from telemetry (`Height`); raw value as transmitted, engineering value after calibration |
| Calibration | Converting a raw value into engineering units (counts to volts, for example) |
| Limit, alarm level | Allowed ranges for a parameter; Yamcs uses WATCH, WARNING, DISTRESS, CRITICAL, SEVERE |
| Housekeeping | Routine telemetry on the spacecraft's own health: power, temperatures, modes |
| Event | A message from the spacecraft about something that happened (a mode change, an error) |
| Significance | How dangerous a command is; the ground asks for more care before sending a dangerous one |
| Command verification | Reports from the spacecraft that a command was accepted, started and completed |
| On-board time (OBT) | The spacecraft's own clock, put in telemetry; correlated with ground time |
| CUC / CDS | CCSDS time code formats: unsegmented (seconds and fractions) and day-segmented |
| PUS | ECSS Packet Utilisation Standard: standard on-board services (verification, housekeeping, events, time, scheduling, …) |
| Transfer frame | Fixed-size container on the space link that carries packets; has its own counters and error check |
| Virtual channel | A separate stream of frames on one link, for example real-time vs recorded telemetry |
| CFDP | CCSDS File Delivery Protocol |
| SLE | Space Link Extension: how a ground station hands frames to a mission control centre over the ground network |
| Pass, AOS, LOS | A period when a ground station can see the spacecraft; acquisition and loss of signal |
| LEO | Low Earth orbit, up to about 2,000 km; an orbit takes about 90 to 100 minutes |
| Eclipse | Time in Earth's shadow: no solar power, batteries discharge, things cool |
| TLE | Two-line element set: a compact orbit description used to predict passes |
| Inclination | The angle between the orbit and the equator; above 90° the orbit runs slightly against Earth's rotation |
| Sun-synchronous orbit | A near-polar orbit (about 98° at 800 km) that crosses each latitude at the same local time every day, so lighting is consistent |

## Reading

* **Yamcs** documentation: <https://docs.yamcs.org> (server manual: links, processors, the mission database, PUS).
* **CCSDS** standards (free, <https://public.ccsds.org>). The "Blue Books" define the standards; "Green Books" explain
  them and are the easier first read:
  * 133.0-B Space Packet Protocol
  * 132.0-B TM and 232.0-B TC Space Data Link Protocols; 732.1-B USLP
  * 301.0-B Time Code Formats
  * 727.0-B CFDP
  * 355.0-B Space Data Link Security
  * 660.0-B XTCE
* **ECSS-E-ST-70-41C**, Telemetry and telecommand packet utilization (PUS): <https://ecss.nl> (free account).
* **Open MCT**: <https://nasa.github.io/openmct>. **cFS**: <https://github.com/nasa/cFS>.
* **SatNOGS**: <https://satnogs.org>. **gr-satellites**: <https://github.com/daniestevez/gr-satellites>.
