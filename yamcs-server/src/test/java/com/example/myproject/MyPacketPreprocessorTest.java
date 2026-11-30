package com.example.myproject;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.ByteBuffer;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.yamcs.TmPacket;
import org.yamcs.events.EventProducerFactory;
import org.yamcs.utils.TimeEncoding;

class MyPacketPreprocessorTest {

    private MyPacketPreprocessor preprocessor;

    @BeforeAll
    static void yamcsTestMode() {
        TimeEncoding.setUp();
        // Events go to an in-memory queue instead of a running Yamcs
        EventProducerFactory.setMockup(true);
    }

    @BeforeEach
    void setUp() {
        EventProducerFactory.getMockupQueue().clear();
        preprocessor = new MyPacketPreprocessor("myproject");
    }

    @Test
    void stampsTheGenerationTimeAndUsesApidAndCountAsTheSequenceCount() {
        TmPacket packet = preprocessor.process(packet(100, 1));

        assertThat(packet).isNotNull();
        assertThat(packet.getGenerationTime()).isPositive();
        assertThat(packet.getSeqCount()).isEqualTo(ByteBuffer.wrap(ccsds(100, 1)).getInt(0));
    }

    @Test
    void dropsAPacketShorterThanACcsdsHeader() {
        assertThat(preprocessor.process(new TmPacket(TimeEncoding.getWallclockTime(), new byte[5]))).isNull();
        assertThat(eventTypes()).containsExactly("SHORT_PACKET");
    }

    @Test
    void warnsOnASequenceCountJumpButKeepsThePacket() {
        preprocessor.process(packet(100, 1));
        preprocessor.process(packet(100, 2));
        assertThat(eventTypes()).as("consecutive counts").isEmpty();

        assertThat(preprocessor.process(packet(100, 5))).isNotNull();
        assertThat(eventTypes()).containsExactly("SEQ_COUNT_JUMP");
    }

    @Test
    void tracksSequenceCountsPerApid() {
        preprocessor.process(packet(100, 1));
        preprocessor.process(packet(200, 1));
        preprocessor.process(packet(100, 2));
        preprocessor.process(packet(200, 2));

        assertThat(eventTypes()).isEmpty();
    }

    @Test
    void sequenceCountsWrapAt14Bits() {
        preprocessor.process(packet(100, 0x3FFE));
        EventProducerFactory.getMockupQueue().clear();

        preprocessor.process(packet(100, 0x3FFF));
        preprocessor.process(packet(100, 0));

        assertThat(eventTypes()).isEmpty();
    }

    @Test
    void theFirstPacketOfAnApidWarnsUnlessItsCountIs1() {
        // The previous count starts at 0, so joining a stream mid-way (e.g. after a restart) gives one warning
        preprocessor.process(packet(100, 42));

        assertThat(eventTypes()).containsExactly("SEQ_COUNT_JUMP");
    }

    private static TmPacket packet(int apid, int seq) {
        return new TmPacket(TimeEncoding.getWallclockTime(), ccsds(apid, seq));
    }

    /** A CCSDS TM packet: version 0, APID, unsegmented sequence flags, 4 data bytes. */
    private static byte[] ccsds(int apid, int seq) {
        return ByteBuffer.allocate(10)
                .putShort((short) (apid & 0x07FF))
                .putShort((short) (0xC000 | (seq & 0x3FFF)))
                .putShort((short) 3)
                .array();
    }

    private static java.util.List<String> eventTypes() {
        return EventProducerFactory.getMockupQueue().stream().map(e -> e.getType()).toList();
    }
}
