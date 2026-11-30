#!/usr/bin/env python3

import argparse
import binascii
import io
import socket
import sys
from struct import unpack_from
from threading import Thread
from time import sleep

parser = argparse.ArgumentParser(description="Yamcs Simulator")
parser.add_argument("--testdata", type=str, default="testdata.ccsds", help="simulated testdata.ccsds data")

# telemetry
parser.add_argument("--tm_host", type=str, default="127.0.0.1", help="TM host")
parser.add_argument("--tm_port", type=int, default=10015, help="TM port")
parser.add_argument("-r", "--rate", type=int, default=1, help="TM playback rate. 1 = 1Hz, 10 = 10Hz, etc.")

# telecommand
parser.add_argument("--tc_host", type=str, default="127.0.0.1", help="TC host")
parser.add_argument("--tc_port", type=int, default=10025, help="TC port")

# Parse the command line only when run as a program, so the tests can import this module
args = vars(parser.parse_args(None if __name__ == "__main__" else []))

# test data
TEST_DATA = args["testdata"]

# telemetry
TM_SEND_ADDRESS = args["tm_host"]
TM_SEND_PORT = args["tm_port"]
RATE = args["rate"]

# telecommand
TC_RECEIVE_ADDRESS = args["tc_host"]
TC_RECEIVE_PORT = args["tc_port"]


def read_packets(path):
    """Yield each CCSDS packet in the file: a 6-byte primary header whose length field is the packet length - 7."""
    with open(path, "rb") as f:
        header = bytearray(6)
        while f.readinto(header) == 6:
            (length,) = unpack_from(">H", header, 4)

            packet = bytearray(length + 7)
            f.seek(-6, io.SEEK_CUR)
            if f.readinto(packet) != len(packet):
                return  # truncated last packet
            yield packet


def send_tm(simulator):
    tm_socket = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)

    simulator.tm_counter = 1
    for packet in read_packets(TEST_DATA):
        try:
            tm_socket.sendto(packet, (TM_SEND_ADDRESS, TM_SEND_PORT))
            simulator.tm_counter += 1
        except OSError as e:
            # Yamcs not up yet (its name doesn't resolve): drop the packet, as UDP would, and keep going
            simulator.tm_errors += 1
            simulator.last_tm_error = str(e)

        sleep(1 / simulator.rate)


def receive_tc(simulator):
    tc_socket = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    tc_socket.bind((TC_RECEIVE_ADDRESS, TC_RECEIVE_PORT))
    while True:
        data, _ = tc_socket.recvfrom(4096)
        simulator.last_tc = data
        simulator.tc_counter += 1


class Simulator:
    def __init__(self, rate):
        self.tm_counter = 0
        self.tm_errors = 0
        self.last_tm_error = None
        self.tc_counter = 0
        self.tm_thread = None
        self.tc_thread = None
        self.last_tc = None
        self.rate = rate

    def start(self):
        self.tm_thread = Thread(target=send_tm, args=(self,))
        self.tm_thread.daemon = True
        self.tm_thread.start()
        self.tc_thread = Thread(target=receive_tc, args=(self,))
        self.tc_thread.daemon = True
        self.tc_thread.start()

    def print_status(self):
        cmdhex = None
        if self.last_tc:
            cmdhex = binascii.hexlify(self.last_tc).decode("ascii")
        status = f"Sent: {self.tm_counter} packets. Received: {self.tc_counter} commands. Last command: {cmdhex}"
        if self.tm_errors:
            status += f" Send errors: {self.tm_errors} (last: {self.last_tm_error})"
        return status


if __name__ == "__main__":
    simulator = Simulator(RATE)
    simulator.start()
    sys.stdout.write("Using playback rate of " + str(RATE) + "Hz, ")
    sys.stdout.write("TM host=" + str(TM_SEND_ADDRESS) + ", TM port=" + str(TM_SEND_PORT) + ", ")
    sys.stdout.write("TC host=" + str(TC_RECEIVE_ADDRESS) + ", TC port=" + str(TC_RECEIVE_PORT) + "\r\n")
    # On a terminal the status line is rewritten in place; in a container log, where \r doesn't work, it is printed
    # as a new line every 10 s (if it changed)
    interactive = sys.stdout.isatty()
    try:
        prev_status = None
        while True:
            status = simulator.print_status()
            if status != prev_status:
                sys.stdout.write("\r" + status if interactive else status + "\n")
                sys.stdout.flush()
                prev_status = status
            sleep(0.5 if interactive else 10)
    except KeyboardInterrupt:
        sys.stdout.write("\n")
        sys.stdout.flush()
