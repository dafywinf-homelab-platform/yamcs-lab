# The quickstart's spacecraft simulator: replays testdata.ccsds to Yamcs over UDP and counts the commands it gets.
#   docker build -t simulator .
#   docker run simulator --tm_host <yamcs> --tc_host 0.0.0.0
FROM python:3.15-slim

RUN useradd --system --uid 10001 simulator
WORKDIR /app
COPY simulator.py testdata.ccsds ./
USER 10001

# 10025/udp: telecommands from Yamcs (link udp-out)
EXPOSE 10025/udp

ENTRYPOINT ["python3", "-u", "simulator.py"]
