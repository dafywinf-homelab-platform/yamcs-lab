# Packages the Yamcs bundle (bin/, etc/, mdb/, lib/) into a JRE image.
#
# Build the bundle first (from yamcs-server/):
#   ./mvnw package -DskipTests
#
# Then build the image (CI builds it after each release; the smoke test builds it too):
#   docker build -f docker/Dockerfile -t yamcs-server .

FROM eclipse-temurin:21-jre AS unpack
# "mvn package" writes target/yamcs-server-<version>-bundle.tar.gz; the wildcard matches exactly one file
COPY target/*-bundle.tar.gz /tmp/bundle.tar.gz
RUN mkdir /opt/yamcs && tar -xzf /tmp/bundle.tar.gz -C /opt/yamcs --strip-components=1

FROM eclipse-temurin:21-jre

# Yamcs runs as an unprivileged user; /yamcs/data is its archive (RocksDB), a volume in Kubernetes. It also writes
# /opt/yamcs/cache (the compiled MDB) at start-up, which can be rebuilt, so it stays in the container
COPY --from=unpack /opt/yamcs /opt/yamcs
RUN groupadd --system --gid 10001 yamcs \
 && useradd --system --uid 10001 --gid yamcs --home-dir /opt/yamcs yamcs \
 && mkdir -p /yamcs/data /opt/yamcs/cache && chown yamcs:yamcs /yamcs/data /opt/yamcs/cache

ENV YAMCS_DATA_DIR=/yamcs/data \
    JAVA_OPTS="-XX:MaxRAMPercentage=75"
USER 10001
WORKDIR /opt/yamcs
VOLUME /yamcs/data

# 8090: web UI and HTTP API. 10015/udp: telemetry in (link udp-in)
EXPOSE 8090 10015/udp

ENTRYPOINT ["bin/yamcsd"]
