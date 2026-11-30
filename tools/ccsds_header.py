"""Decode the 6-byte CCSDS space packet primary header of a packet given in hex.

python3 tools/ccsds_header.py 1065c000000300020001
"""

import sys

FLAGS = {0b00: "continuation", 0b01: "first segment", 0b10: "last segment", 0b11: "standalone"}


def decode(packet: bytes) -> dict:
    if len(packet) < 6:
        raise ValueError("a CCSDS primary header is 6 bytes")
    word1, word2, length = (int.from_bytes(packet[i : i + 2], "big") for i in (0, 2, 4))
    return {
        "version": word1 >> 13,
        "type": "TC (command)" if word1 >> 12 & 1 else "TM (telemetry)",
        "secondary header": bool(word1 >> 11 & 1),
        "APID": word1 & 0x7FF,
        "sequence flags": FLAGS[word2 >> 14],
        "sequence count": word2 & 0x3FFF,
        "data field bytes": length + 1,
        "user data (hex)": packet[6:].hex(),
    }


if __name__ == "__main__":
    for name, value in decode(bytes.fromhex(sys.argv[1])).items():
        print(f"{name:>18}: {value}")
