# yamcs-lab

[Yamcs](https://yamcs.org) mission control with a simulated spacecraft, built and released the same way as
[ddd-microservices-lab](https://github.com/dafywinf/ddd-microservices-lab) and deployed to the homelab k3s cluster by
Argo CD from [yamcs-lab-deploy](https://github.com/dafywinf-homelab-platform/yamcs-lab-deploy).

Started from [yamcs/quickstart](https://github.com/yamcs/quickstart) at `9beaf62` (2026-10-20). It is a copy, not a
fork: Yamcs itself is kept current by Renovate (below); to look at later changes to the template,
`git remote add upstream https://github.com/yamcs/quickstart.git && git fetch upstream && git diff 9beaf62 upstream/main`.

## Layout

```
yamcs-server/        the Yamcs application: config (src/main/yamcs/etc), MDB (src/main/yamcs/mdb/xtce.xml),
                     packet pre/post-processors (src/main/java), tests, docker/Dockerfile
simulator/           the quickstart's simulator: replays testdata.ccsds as telemetry, counts commands
release/, release.config.mjs, package.json   semantic-release, one version line per folder
.github/workflows/   yamcs-server CI, simulator CI, PR title check
renovate.json        dependency updates, including Yamcs itself
```

## Run it locally

```sh
cd yamcs-server && ./mvnw yamcs:run          # Yamcs on http://localhost:8090
cd simulator && python3 simulator.py         # telemetry to localhost:10015, commands on localhost:10025
```

Or as containers, the way the cluster runs them:

```sh
(cd yamcs-server && ./mvnw package -DskipTests && docker build -f docker/Dockerfile -t yamcs-server .)
(cd simulator && docker build -t yamcs-simulator .)
docker network create yamcs-lab
docker run -d --network yamcs-lab --name simulator yamcs-simulator --tm_host yamcs --tc_host 0.0.0.0
docker run -d --network yamcs-lab --name yamcs -p 8090:8090 -e YAMCS_TC_HOST=simulator yamcs-server
```

Start the simulator first: see [the command host](docs/release-and-delivery.md#the-command-host).

## Settings (environment variables)

| Variable | Default | Used for |
|---|---|---|
| `YAMCS_DATA_DIR` | `yamcs-data` (image: `/yamcs/data`) | The archive (RocksDB). A volume in Kubernetes |
| `YAMCS_SECRET_KEY` | `changeme` | Yamcs' signing key. A SealedSecret in Kubernetes |
| `YAMCS_TC_HOST` | `localhost` | Where link `udp-out` sends commands: the simulator |
| `JAVA_OPTS` | `-XX:MaxRAMPercentage=75` | JVM options |

## Tests

| | What | Where |
|---|---|---|
| yamcs-server unit tests | `MyPacketPreprocessor` (sequence counts, short packets), `MyCommandPostprocessor` (length, sequence count, command history) | `./mvnw test` |
| yamcs-server smoke test | The release image and the simulator in Docker: MDB loaded, telemetry received and decoded, battery voltage checked against its alarm limits, a command reaches the simulator, archive in `/yamcs/data` | `./mvnw verify` (needs Docker) |
| simulator | ruff, packet reading, keeps sending while Yamcs is unreachable | `cd simulator && pip install -r requirements-dev.txt && ruff check . && pytest` |

How releases are made and reach SIT: [Release and delivery](docs/release-and-delivery.md).

To see how mission control and CCSDS work, try the [demos](docs/demos.md) against SIT; the
[learning path](docs/learning-path.md) has the next steps, the tools for each, and a glossary.
