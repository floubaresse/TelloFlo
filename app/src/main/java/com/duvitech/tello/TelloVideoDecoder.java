package com.duvitech.tello;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.util.Log;
import android.view.Surface;

import java.io.FileDescriptor;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.nio.ByteBuffer;

public class TelloVideoDecoder extends Thread {
    private static final String TAG = "TelloVideoDecoder";
    private static final int VIDEO_PORT = 11111;
    private static final int BUFFER_SIZE = 2048;
    private static final int MAX_FRAME_SIZE = 65536;

    private MediaCodec decoder;
    private DatagramSocket socket;
    private Surface surface;
    private volatile boolean running = false;

    // MP4 recording via MediaMuxer
    private volatile boolean recording = false;
    private MediaMuxer muxer;
    private int muxerTrackIndex = -1;
    private volatile byte[] streamSps, streamPps;
    private long muxerStartUs = -1;

    // Snapshot callback
    public interface FrameCallback { void onFrame(byte[] data, int length); }
    private volatile FrameCallback snapshotCallback;

    // H.264 SPS and PPS for Tello 960x720
    static final byte[] SPS = {0, 0, 0, 1, 103, 66, 0, 42, (byte)149, (byte)168, 30, 0, (byte)137, (byte)249, 102, (byte)224, 32, 32, 32, 64};
    static final byte[] PPS = {0, 0, 0, 1, 104, (byte)206, 60, (byte)128};

    public TelloVideoDecoder(Surface surface) { this.surface = surface; }

    public void startDecoding() { running = true; start(); }

    public void stopDecoding() {
        running = false;
        stopRecording();
        if (socket != null && !socket.isClosed()) socket.close();
        if (decoder != null) {
            try { decoder.stop(); decoder.release(); } catch (Exception e) { Log.e(TAG, e.getMessage()); }
        }
    }

    public void startRecording(FileDescriptor fd) throws IOException {
        startRecording(new MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4), "fd");
    }

    public void startRecording(String path) throws IOException {
        startRecording(new MediaMuxer(path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4), path);
    }

    // The muxer track is added once a keyframe with the stream's own SPS/PPS arrives
    private synchronized void startRecording(MediaMuxer newMuxer, String label) {
        muxer = newMuxer;
        muxerTrackIndex = -1;
        muxerStartUs = -1;
        recording = true;
        Log.d(TAG, "Recording armed: " + label);
    }

    private void startMuxerTrack() {
        MediaFormat format = MediaFormat.createVideoFormat("video/avc", 960, 720);
        format.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
        format.setByteBuffer("csd-0", ByteBuffer.wrap(streamSps));
        format.setByteBuffer("csd-1", ByteBuffer.wrap(streamPps));
        muxerTrackIndex = muxer.addTrack(format);
        muxer.start();
        Log.d(TAG, "Recording started");
    }

    public synchronized void stopRecording() {
        recording = false;
        if (muxer != null) {
            try {
                if (muxerTrackIndex >= 0) muxer.stop();
                muxer.release();
            } catch (Exception e) { Log.e(TAG, "Muxer stop: " + e.getMessage()); }
            muxer = null;
            muxerTrackIndex = -1;
            muxerStartUs = -1;
            Log.d(TAG, "Recording stopped");
        }
    }

    // Extracts SPS (type 7) and PPS (type 8) NAL units, each prefixed with a 4-byte start code
    private void captureParameterSets(byte[] data, int length) {
        for (int i = 0; i + 4 < length; i++) {
            int sc;
            if (data[i] == 0 && data[i+1] == 0 && data[i+2] == 1) sc = 3;
            else if (data[i] == 0 && data[i+1] == 0 && data[i+2] == 0 && data[i+3] == 1) sc = 4;
            else continue;
            int type = data[i + sc] & 0x1F;
            if (type != 7 && type != 8) { i += sc - 1; continue; }
            int end = length;
            for (int j = i + sc; j + 2 < length; j++) {
                if (data[j] == 0 && data[j+1] == 0 && (data[j+2] == 1 || (data[j+2] == 0 && j + 3 < length && data[j+3] == 1))) {
                    end = j;
                    break;
                }
            }
            byte[] nal = new byte[4 + end - i - sc];
            nal[3] = 1;
            System.arraycopy(data, i + sc, nal, 4, nal.length - 4);
            if (type == 7) streamSps = nal; else streamPps = nal;
            i = end - 1;
        }
    }

    public boolean isRecording() { return recording; }

    public void requestSnapshot(FrameCallback cb) { snapshotCallback = cb; }

    private void initDecoder() throws IOException {
        MediaFormat format = MediaFormat.createVideoFormat("video/avc", 960, 720);
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, MAX_FRAME_SIZE);
        format.setByteBuffer("csd-0", ByteBuffer.wrap(SPS));
        format.setByteBuffer("csd-1", ByteBuffer.wrap(PPS));
        decoder = MediaCodec.createDecoderByType("video/avc");
        decoder.configure(format, surface, null, 0);
        decoder.start();
        Log.d(TAG, "MediaCodec decoder started");
    }

    @Override
    public void run() {
        try {
            socket = new DatagramSocket(VIDEO_PORT);
            initDecoder();

            byte[] recvBuf  = new byte[BUFFER_SIZE];
            byte[] frameBuf = new byte[MAX_FRAME_SIZE];
            int frameLen = 0;

            socket.setSoTimeout(3000);
            Log.d(TAG, "Listening on UDP port " + VIDEO_PORT);
            int packetCount = 0;

            while (running) {
                DatagramPacket packet = new DatagramPacket(recvBuf, recvBuf.length);
                try {
                    socket.receive(packet);
                } catch (java.net.SocketTimeoutException ste) {
                    continue;
                }
                int len = packet.getLength();
                packetCount++;
                if (packetCount <= 5 || packetCount % 500 == 0)
                    Log.d(TAG, "Packet #" + packetCount + " len=" + len);

                if (frameLen + len > MAX_FRAME_SIZE) frameLen = 0;
                System.arraycopy(packet.getData(), 0, frameBuf, frameLen, len);
                frameLen += len;

                if (len < 1460) {
                    captureParameterSets(frameBuf, frameLen);
                    // MP4 recording
                    synchronized (this) {
                        if (recording && muxer != null && containsPicture(frameBuf, frameLen)) {
                            try {
                                if (muxerTrackIndex < 0) {
                                    if (streamSps != null && streamPps != null && isKeyFrame(frameBuf, frameLen))
                                        startMuxerTrack();
                                }
                                if (muxerTrackIndex >= 0) {
                                    long nowUs = System.nanoTime() / 1000;
                                    if (muxerStartUs < 0) muxerStartUs = nowUs;
                                    MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                                    info.offset = 0;
                                    info.size = frameLen;
                                    info.presentationTimeUs = nowUs - muxerStartUs;
                                    info.flags = isKeyFrame(frameBuf, frameLen) ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                                    muxer.writeSampleData(muxerTrackIndex, ByteBuffer.wrap(frameBuf, 0, frameLen), info);
                                }
                            } catch (Exception e) { Log.e(TAG, "Muxer write: " + e.getMessage()); }
                        }
                    }
                    // snapshot callback
                    FrameCallback cb = snapshotCallback;
                    if (cb != null) {
                        byte[] copy = new byte[frameLen];
                        System.arraycopy(frameBuf, 0, copy, 0, frameLen);
                        cb.onFrame(copy, frameLen);
                        snapshotCallback = null;
                    }
                    feedDecoder(frameBuf, frameLen);
                    frameLen = 0;
                }
            }
        } catch (Exception e) {
            if (running) Log.e(TAG, "Video error: " + e.getMessage());
        }
    }

    private void feedDecoder(byte[] data, int length) {
        try {
            int inputIndex = decoder.dequeueInputBuffer(10000);
            if (inputIndex >= 0) {
                ByteBuffer inputBuffer = decoder.getInputBuffer(inputIndex);
                inputBuffer.clear();
                inputBuffer.put(data, 0, length);
                decoder.queueInputBuffer(inputIndex, 0, length, System.nanoTime() / 1000, 0);
            }
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int outputIndex = decoder.dequeueOutputBuffer(info, 10000);
            if (outputIndex >= 0) decoder.releaseOutputBuffer(outputIndex, true);
        } catch (Exception e) {
            Log.e(TAG, "Decoder feed error: " + e.getMessage());
        }
    }

    private boolean isKeyFrame(byte[] data, int length) {
        for (int i = 0; i < length - 4; i++) {
            if (data[i] == 0 && data[i+1] == 0 && data[i+2] == 0 && data[i+3] == 1) {
                if ((data[i+4] & 0x1F) == 5) return true;
            }
        }
        return false;
    }

    private boolean containsPicture(byte[] data, int length) {
        for (int i = 0; i < length - 4; i++) {
            if (data[i] == 0 && data[i+1] == 0 && data[i+2] == 0 && data[i+3] == 1) {
                int t = data[i+4] & 0x1F;
                if (t == 1 || t == 5) return true;
            }
        }
        return false;
    }
}
