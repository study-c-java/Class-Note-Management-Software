package com.keji.notes;

import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.Build;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;

final class MediaNoteInputs {
    private static final int IMAGE_EDGE = 3072;

    static Bitmap imageBitmap(File file) throws IOException {
        Bitmap bitmap;
        if (Build.VERSION.SDK_INT >= 28) {
            bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file), (decoder, info, source) -> {
                int width = info.getSize().getWidth();
                int height = info.getSize().getHeight();
                float scale = Math.min(1f, IMAGE_EDGE / (float) Math.max(width, height));
                decoder.setTargetSize(Math.max(1, Math.round(width * scale)), Math.max(1, Math.round(height * scale)));
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            });
        } else {
            android.graphics.BitmapFactory.Options options = new android.graphics.BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeFile(file.getPath(), options);
            options.inSampleSize = 1;
            while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > IMAGE_EDGE) options.inSampleSize *= 2;
            options.inJustDecodeBounds = false;
            bitmap = android.graphics.BitmapFactory.decodeFile(file.getPath(), options);
        }
        if (bitmap == null) throw new IOException("无法读取图片，请使用 JPG 或 PNG");
        return bitmap;
    }

    interface AudioPart { void accept(int number, byte[] pcm, int size, int rate, int channels) throws Exception; }

    static void eachAudioPart(File file, AudioPart consumer) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(file.getPath());
            for (int index = 0; index < extractor.getTrackCount(); index++) {
                MediaFormat format = extractor.getTrackFormat(index);
                String mime = format.getString(MediaFormat.KEY_MIME);
                if (mime == null || !mime.startsWith("audio/")) continue;
                extractor.selectTrack(index);
                decodeAudio(extractor, format, mime, consumer);
                return;
            }
            throw new IOException("录音文件没有可读取的音轨");
        } finally {
            extractor.release();
        }
    }

    private static void decodeAudio(MediaExtractor extractor, MediaFormat format, String mime,
                                    AudioPart consumer) throws Exception {
        MediaCodec decoder = MediaCodec.createDecoderByType(mime);
        try {
            decoder.configure(format, null, null, 0);
            decoder.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            WaveParts parts = new WaveParts(consumer);
            boolean inputEnded = false;
            long lastOutput = android.os.SystemClock.elapsedRealtime();
            while (true) {
                WorkCancellation.checkpoint();
                if (!inputEnded) {
                    int inputIndex = decoder.dequeueInputBuffer(10000);
                    if (inputIndex >= 0) {
                        ByteBuffer input = decoder.getInputBuffer(inputIndex);
                        int size = extractor.readSampleData(input, 0);
                        inputEnded = size < 0;
                        decoder.queueInputBuffer(inputIndex, 0, inputEnded ? 0 : size,
                            inputEnded ? 0 : extractor.getSampleTime(),
                            inputEnded ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
                        if (!inputEnded) extractor.advance();
                    }
                }
                int outputIndex = decoder.dequeueOutputBuffer(info, 10000);
                if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    parts.setFormat(decoder.getOutputFormat());
                } else if (outputIndex >= 0) {
                    try {
                        if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            ByteBuffer output = decoder.getOutputBuffer(outputIndex);
                            output.position(info.offset).limit(info.offset + info.size);
                            parts.append(output);
                        }
                    } finally {
                        decoder.releaseOutputBuffer(outputIndex, false);
                    }
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                    lastOutput = android.os.SystemClock.elapsedRealtime();
                } else if (android.os.SystemClock.elapsedRealtime() - lastOutput > 15000) {
                    throw new IOException("录音解码超时，请检查文件后重试");
                }
            }
            parts.finish();
        } catch (IllegalStateException | IllegalArgumentException error) {
            throw new IOException("无法解码录音，请检查文件格式", error);
        } finally {
            decoder.release();
        }
    }

    private static final class WaveParts {
        private final AudioPart consumer;
        private byte[] pcm;
        private int sampleRate;
        private int channels;
        private int size;
        private int number;

        WaveParts(AudioPart consumer) {
            this.consumer = consumer;
        }

        void setFormat(MediaFormat format) throws Exception {
            int rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int count = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            int encoding = format.containsKey(MediaFormat.KEY_PCM_ENCODING)
                ? format.getInteger(MediaFormat.KEY_PCM_ENCODING) : AudioFormat.ENCODING_PCM_16BIT;
            if (rate <= 0 || count <= 0 || encoding != AudioFormat.ENCODING_PCM_16BIT) {
                throw new IOException("录音解码后的采样格式不受支持");
            }
            if (pcm != null && rate == sampleRate && count == channels) return;
            emit();
            sampleRate = rate;
            channels = count;
            int frameBytes = channels * 2;
            // Bound the amount of decoded audio held in memory.
            int frames = (int) Math.min(60L * sampleRate, (4 * 1024 * 1024) / frameBytes);
            pcm = new byte[frames * frameBytes];
        }

        void append(ByteBuffer output) throws Exception {
            if (pcm == null) throw new IOException("无法读取录音的采样格式");
            while (output.hasRemaining()) {
                int length = Math.min(output.remaining(), pcm.length - size);
                output.get(pcm, size, length);
                size += length;
                if (size == pcm.length) emit();
            }
        }

        void finish() throws Exception {
            emit();
            if (number == 0) throw new IOException("录音没有可转写的音频");
        }

        private void emit() throws Exception {
            if (size == 0) return;
            int frameBytes = channels * 2;
            if (size % frameBytes != 0) throw new IOException("录音的采样数据不完整");
            consumer.accept(++number, pcm, size, sampleRate, channels);
            size = 0;
        }
    }

}
