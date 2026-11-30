package com.example.myproject;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.nio.ByteBuffer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.yamcs.cmdhistory.CommandHistoryPublisher;
import org.yamcs.commanding.PreparedCommand;

class MyCommandPostprocessorTest {

    private final CommandHistoryPublisher commandHistory = mock(CommandHistoryPublisher.class);
    private MyCommandPostprocessor postprocessor;

    @BeforeEach
    void setUp() {
        postprocessor = new MyCommandPostprocessor();
        postprocessor.setCommandHistoryPublisher(commandHistory);
    }

    @Test
    void setsTheCcsdsPacketLength() {
        byte[] binary = postprocessor.process(new PreparedCommand(command(12)));

        assertThat(ByteBuffer.wrap(binary).getShort(4)).isEqualTo((short) (12 - 7));
    }

    @Test
    void numbersCommandsWithTheCcsdsSequenceCount() {
        int first = seqCount(postprocessor.process(new PreparedCommand(command(12))));
        int second = seqCount(postprocessor.process(new PreparedCommand(command(12))));

        assertThat(second).isEqualTo((first + 1) & 0x3FFF);
    }

    @Test
    void recordsTheSequenceCountAndFinalBinaryInCommandHistory() {
        byte[] binary = postprocessor.process(new PreparedCommand(command(12)));

        verify(commandHistory).publish(any(), eq("ccsds-seqcount"), eq(seqCount(binary)));
        verify(commandHistory).publish(any(), eq(PreparedCommand.CNAME_BINARY), eq(binary));
    }

    /** A CCSDS TC packet header (APID 1) with a wrong length field, as Yamcs encodes it before postprocessing. */
    private static byte[] command(int length) {
        return ByteBuffer.allocate(length).putShort((short) 0x1801).putShort((short) 0xC000).putShort((short) 0).array();
    }

    private static int seqCount(byte[] binary) {
        return ByteBuffer.wrap(binary).getShort(2) & 0x3FFF;
    }
}
