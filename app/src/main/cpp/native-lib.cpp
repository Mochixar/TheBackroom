#include <jni.h>
#include <oboe/Oboe.h>
#include <vector>
#include <mutex>
#include <cmath>
#include <memory>

class BackroomAudioEngine : public oboe::AudioStreamDataCallback {
public:
    void Start() {
        oboe::AudioStreamBuilder builder;
        builder.setPerformanceMode(oboe::PerformanceMode::LowLatency)
                ->setSharingMode(oboe::SharingMode::Exclusive)
                ->setFormat(oboe::AudioFormat::Float)
                ->setChannelCount(oboe::ChannelCount::Mono)
                ->setDataCallback(this)
                ->openStream(mStream);
        if (mStream) {
            mStream->requestStart();
        }
    }

    void SetPitch(float pitch) { mPitchFactor = pitch; }
    void SetReverb(float level) { mReverbLevel = level; }
    void SetSyncOffset(int64_t offsetNanoseconds) {
        mLatencyCompFrames = (offsetNanoseconds * 44100) / 1000000000;
    }

    void PushAudioData(const float* data, int32_t numFrames) {
        std::lock_guard<std::mutex> lock(mBufferMutex);
        for (int i = 0; i < numFrames; ++i) {
            float processed = ApplyPitchShift(data[i]);
            processed = ApplyReverb(processed);
            mAudioBuffer.push_back(processed);
        }
    }

    oboe::DataCallbackResult onAudioReady(oboe::AudioStream *oboeStream, void *audioData, int32_t numFrames) override {
        auto *outputData = static_cast<float *>(audioData);
        std::lock_guard<std::mutex> lock(mBufferMutex);

        int32_t effectiveFrames = numFrames + static_cast<int32_t>(mLatencyCompFrames);
        if (effectiveFrames < 0) effectiveFrames = 0;

        if (mAudioBuffer.size() >= static_cast<size_t>(effectiveFrames) && effectiveFrames > 0) {
            for (int i = 0; i < numFrames; ++i) {
                outputData[i] = (static_cast<size_t>(i) < mAudioBuffer.size()) ? mAudioBuffer[i] : 0.0f;
            }
            mAudioBuffer.erase(mAudioBuffer.begin(), mAudioBuffer.begin() + numFrames);
        } else {
            for (int i = 0; i < numFrames; ++i) outputData[i] = 0.0f;
        }
        return oboe::DataCallbackResult::Continue;
    }

private:
    float ApplyPitchShift(float input) {
        mPhase += mPitchFactor;
        if (mPhase >= kBufferSize) mPhase -= kBufferSize;
        int index = static_cast<int>(mPhase);
        float frac = mPhase - index;
        float out = mDelayBuffer[index] * (1.0f - frac) + mDelayBuffer[(index + 1) % kBufferSize] * frac;
        mDelayBuffer[mWritePos] = input;
        mWritePos = (mWritePos + 1) % kBufferSize;
        return out;
    }

    float ApplyReverb(float input) {
        float delayed = mReverbBuffer[mReverbPos];
        float out = input + (delayed * mReverbLevel);
        mReverbBuffer[mReverbPos] = input + (delayed * 0.5f);
        mReverbPos = (mReverbPos + 1) % kReverbSize;
        return out;
    }

    std::shared_ptr<oboe::AudioStream> mStream;
    std::vector<float> mAudioBuffer;
    std::mutex mBufferMutex;
    int64_t mLatencyCompFrames = 0;

    static const int kBufferSize = 4096;
    float mDelayBuffer[kBufferSize] = {0};
    float mPhase = 0;
    float mPitchFactor = 1.0f;
    int mWritePos = 0;

    static const int kReverbSize = 8192;
    float mReverbBuffer[kReverbSize] = {0};
    int mReverbPos = 0;
    float mReverbLevel = 0.0f;
};

static BackroomAudioEngine engine;

extern "C" JNIEXPORT void JNICALL
Java_com_sean_thebackroom_MainActivity_startAudioEngine(JNIEnv *env, jobject) {
    engine.Start();
}

extern "C" JNIEXPORT void JNICALL
Java_com_sean_thebackroom_MainActivity_writeAudioData(JNIEnv *env, jobject, jfloatArray data, jint numFrames) {
    jfloat* frames = env->GetFloatArrayElements(data, nullptr);
    engine.PushAudioData(frames, numFrames);
    env->ReleaseFloatArrayElements(data, frames, JNI_ABORT);
}

extern "C" JNIEXPORT void JNICALL
Java_com_sean_thebackroom_MainActivity_updateEffects(JNIEnv *env, jobject, jfloat pitch, jfloat reverb) {
    engine.SetPitch(pitch);
    engine.SetReverb(reverb);
}

extern "C" JNIEXPORT void JNICALL
Java_com_sean_thebackroom_MainActivity_setSyncOffset(JNIEnv *env, jobject, jlong offset) {
    engine.SetSyncOffset(offset);
}