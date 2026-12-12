#pragma once

#include <jni.h>
#include <cstdint>
#include <vector>

#include "cosmos/math.h"
#include "cosmos/stroke.h"
#include "cosmos/tessellation.h"
#include "cosmos/cutter.h"
#include "cosmos/interpolator.h"

namespace cosmos {

// Convert a Java float[] to a std::vector<float>.
std::vector<float> toFloatVector(JNIEnv* env, jfloatArray arr);

// Convert a Java int[] to a std::vector<uint32_t>.
std::vector<uint32_t> toUIntVector(JNIEnv* env, jintArray arr);

// Convert a Java long[] to a std::vector<int64_t>.
std::vector<int64_t> toLongVector(JNIEnv* env, jlongArray arr);

// Convert std::vector<float> into a Java float[] (fills up to length).
jfloatArray toFloatArray(JNIEnv* env, const std::vector<float>& v);

// Convert std::vector<uint32_t> into a Java int[].
jintArray toIntArray(JNIEnv* env, const std::vector<uint32_t>& v);

// Build a Java Stroke object from a native Stroke.
jobject toJavaStroke(JNIEnv* env, const Stroke& stroke);

// Build a Java MeshData (two arrays: vertices, indices) from a native MeshData.
jobject toJavaMeshData(JNIEnv* env, const MeshData& mesh);

// ------------------------------------------------------------------
// JNI exports (registered dynamically or via mangled names)
// ------------------------------------------------------------------

JNIEXPORT jobject JNICALL
Java_com_abhiproooo_cosmos_app_NativeLib_tessellateRibbon(JNIEnv* env, jobject /*thiz*/,
                                                          jfloatArray px, jfloatArray py, jfloatArray pz,
                                                          jfloatArray pressures,
                                                          jfloat width, jfloat minPressureScale,
                                                          jint colorArgb, jboolean capRound,
                                                          jboolean closed);

JNIEXPORT jobject JNICALL
Java_com_abhiproooo_cosmos_app_NativeLib_tessellateFill(JNIEnv* env, jobject /*thiz*/,
                                                         jfloatArray px, jfloatArray py, jfloatArray pz,
                                                         jint colorArgb,
                                                         jobjectArray holeXArrays, jobjectArray holeYArrays);

JNIEXPORT jobject JNICALL
Java_com_abhiproooo_cosmos_app_NativeLib_tessellateStamps(JNIEnv* env, jobject /*thiz*/,
                                                           jfloatArray px, jfloatArray py, jfloatArray pz,
                                                           jint colorArgb, jfloat width, jint lineType);

JNIEXPORT jobjectArray JNICALL
Java_com_abhiproooo_cosmos_app_NativeLib_trim(JNIEnv* env, jobject /*thiz*/,
                                               jlongArray ids, jfloatArray px, jfloatArray py, jfloatArray pz,
                                               jfloatArray pressures, jbooleanArray closed,
                                               jintArray materialIds,
                                               jfloatArray lassoX, jfloatArray lassoY,
                                               jfloat threshold, jboolean flatCaps,
                                               jbooleanArray materialLocked);

JNIEXPORT jobjectArray JNICALL
Java_com_abhiproooo_cosmos_app_NativeLib_carve(JNIEnv* env, jobject /*thiz*/,
                                               jlongArray ids, jfloatArray px, jfloatArray py, jfloatArray pz,
                                               jfloatArray pressures, jbooleanArray closed,
                                               jintArray materialIds,
                                               jbooleanArray fillOnly,
                                               jfloatArray lassoX, jfloatArray lassoY,
                                               jobjectArray materialFills,  // object array of booleans per stroke
                                               jobjectArray materialOutlines, // object array of booleans per stroke
                                               jbooleanArray materialLocked);

JNIEXPORT jobjectArray JNICALL
Java_com_abhiproooo_cosmos_app_NativeLib_interpolate(JNIEnv* env, jobject /*thiz*/,
                                                     jobject fromStrokes, jobject toStrokes,
                                                     jfloat factor, jint flipMode,
                                                     jboolean smooth, jint iterations);

} // namespace cosmos
