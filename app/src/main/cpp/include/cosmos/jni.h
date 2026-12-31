#pragma once

#include <jni.h>
#include "cosmos/math.h"
#include "cosmos/stroke.h"
#include "cosmos/tessellation.h"
#include "cosmos/cutter.h"
#include "cosmos/interpolator.h"

extern "C" {

JNIEXPORT jobject JNICALL
Java_com_abhiproooo_cosmos_app_NativeLib_tessellateRibbon(
    JNIEnv* env, jobject thiz,
    jfloatArray px, jfloatArray py, jfloatArray pz, jfloatArray pressures,
    jfloat width, jfloat minPressureScale, jint colorArgb,
    jboolean capRound, jboolean closed);

JNIEXPORT jobject JNICALL
Java_com_abhiproooo_cosmos_app_NativeLib_tessellateFill(
    JNIEnv* env, jobject thiz,
    jfloatArray px, jfloatArray py, jfloatArray pz, jint colorArgb,
    jfloatArray holeX, jfloatArray holeY, jintArray holePointCounts);

JNIEXPORT jobject JNICALL
Java_com_abhiproooo_cosmos_app_NativeLib_tessellateStamps(
    JNIEnv* env, jobject thiz,
    jfloatArray px, jfloatArray py, jfloatArray pz,
    jint colorArgb, jfloat width, jint lineType);

JNIEXPORT jobjectArray JNICALL
Java_com_abhiproooo_cosmos_app_NativeLib_trim(
    JNIEnv* env, jobject thiz,
    jlongArray ids, jintArray pointCounts,
    jfloatArray px, jfloatArray py, jfloatArray pz, jfloatArray pressures,
    jbooleanArray closed, jintArray materialIds,
    jfloatArray widths, jintArray colors, jfloatArray minPressureScales,
    jfloatArray opacities, jfloatArray roughnesses, jfloatArray bleeds,
    jbooleanArray capRounds, jbooleanArray fillOnly, jbooleanArray outlineOnly,
    jintArray modes, jbooleanArray userLocked,
    jfloatArray lassoX, jfloatArray lassoY,
    jfloat threshold, jboolean flatCaps);

JNIEXPORT jobjectArray JNICALL
Java_com_abhiproooo_cosmos_app_NativeLib_carve(
    JNIEnv* env, jobject thiz,
    jlongArray ids, jintArray pointCounts,
    jfloatArray px, jfloatArray py, jfloatArray pz, jfloatArray pressures,
    jbooleanArray closed, jintArray materialIds,
    jfloatArray widths, jintArray colors, jfloatArray minPressureScales,
    jfloatArray opacities, jfloatArray roughnesses, jfloatArray bleeds,
    jbooleanArray capRounds, jbooleanArray fillOnly, jbooleanArray outlineOnly,
    jintArray modes, jbooleanArray userFillable, jbooleanArray userOutline,
    jbooleanArray userLocked,
    jfloatArray lassoX, jfloatArray lassoY);

JNIEXPORT jobjectArray JNICALL
Java_com_abhiproooo_cosmos_app_NativeLib_interpolate(
    JNIEnv* env, jobject thiz,
    jobjectArray fromArr, jobjectArray toArr,
    jfloat factor, jint flipMode, jboolean smooth, jint iterations);

}
