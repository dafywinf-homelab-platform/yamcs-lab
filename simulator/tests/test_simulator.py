"""Unit tests for the simulator: reading the CCSDS test data, and the status line."""

import os
import sys
from struct import unpack_from

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
import simulator  # noqa: E402

TEST_DATA = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "testdata.ccsds")


def test_test_data_is_a_sequence_of_whole_ccsds_packets():
    total = 0
    count = 0
    for packet in simulator.read_packets(TEST_DATA):
        (length,) = unpack_from(">H", packet, 4)
        assert len(packet) == length + 7
        total += len(packet)
        count += 1
    assert count > 80_000  # a full day at 1 Hz
    assert total == os.path.getsize(TEST_DATA)


def test_a_truncated_last_packet_is_dropped(tmp_path):
    first = next(simulator.read_packets(TEST_DATA))
    path = tmp_path / "truncated.ccsds"
    path.write_bytes(bytes(first) + bytes(first)[:-3])
    assert [bytes(p) for p in simulator.read_packets(path)] == [bytes(first)]


def test_status_reports_counts_and_the_last_command_in_hex():
    sim = simulator.Simulator(rate=1)
    sim.tm_counter = 5
    sim.tc_counter = 1
    sim.last_tc = b"\x18\x01\xc0"
    assert sim.print_status() == "Sent: 5 packets. Received: 1 commands. Last command: 1801c0"


def test_telemetry_keeps_going_while_yamcs_cannot_be_reached(tmp_path, monkeypatch):
    first = bytes(next(simulator.read_packets(TEST_DATA)))
    path = tmp_path / "two.ccsds"
    path.write_bytes(first * 2)
    monkeypatch.setattr(simulator, "TEST_DATA", str(path))
    monkeypatch.setattr(simulator, "TM_SEND_ADDRESS", "yamcs.invalid")  # never resolves (RFC 2606)

    sim = simulator.Simulator(rate=1000)
    simulator.send_tm(sim)  # returns instead of raising

    assert sim.tm_errors == 2
    assert "Send errors: 2" in sim.print_status()
