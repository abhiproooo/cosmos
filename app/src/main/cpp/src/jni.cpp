#include "cosmos/jni.h"
#include "cosmos/tessellation.h"
#include "cosmos/cutter.h"
#include "cosmos/interpolator.h"
#include <jni.h>
#include <vector>
#include <cstring>

namespace {

// ------------------------------------------------------------------ helpers

jfloatArray toFloatArray(JNIEnv* env, const std::vector<float>& v) {
    jfloatArray arr = env->NewFloatArray(static_cast<jsize>(v.size()));
    if (arr && !v.empty()) env->SetFloatArrayRegion(arr, 0, static_cast<jsize>(v.size()), v.data());
    return arr;
}

jintArray toIntArray(JNIEnv* env, const std::vector<int32_t>& v) {
    jintArray arr = env->NewIntArray(static_cast<jsize>(v.size()));
    if (arr && !v.empty()) env->SetIntArrayRegion(arr, 0, static_cast<jsize>(v.size()), v.data());
    return arr;
}

jlongArray toLongArray(JNIEnv* env, const std::vector<int64_t>& v) {
    jlongArray arr = env->NewLongArray(static_cast<jsize>(v.size()));
    if (arr && !v.empty()) env->SetLongArrayRegion(arr, 0, static_cast<jsize>(v.size()), v.data());
    return arr;
}

jbooleanArray toBooleanArray(JNIEnv* env, const std::vector<bool>& v) {
    std::vector<jboolean> tmp(v.begin(), v.end());
    jbooleanArray arr = env->NewBooleanArray(static_cast<jsize>(tmp.size()));
    if (arr && !tmp.empty()) env->SetBooleanArrayRegion(arr, 0, static_cast<jsize>(tmp.size()), tmp.data());
    return arr;
}

std::vector<float> fromFloatArray(JNIEnv* env, jfloatArray arr) {
    std::vector<float> v;
    if (!arr) return v;
    jsize len = env->GetArrayLength(arr);
    v.resize(len);
    if (len > 0) env->GetFloatArrayRegion(arr, 0, len, v.data());
    return v;
}

std::vector<int32_t> fromIntArray(JNIEnv* env, jintArray arr) {
    std::vector<int32_t> v;
    if (!arr) return v;
    jsize len = env->GetArrayLength(arr);
    v.resize(len);
    if (len > 0) env->GetIntArrayRegion(arr, 0, len, v.data());
    return v;
}

std::vector<int64_t> fromLongArray(JNIEnv* env, jlongArray arr) {
    std::vector<int64_t> v;
    if (!arr) return v;
    jsize len = env->GetArrayLength(arr);
    v.resize(len);
    if (len > 0) env->GetLongArrayRegion(arr, 0, len, v.data());
    return v;
}

std::vector<bool> fromBooleanArray(JNIEnv* env, jbooleanArray arr) {
    std::vector<bool> v;
    if (!arr) return v;
    jsize len = env->GetArrayLength(arr);
    v.resize(len);
    if (len > 0) {
        std::vector<jboolean> tmp(len);
        env->GetBooleanArrayRegion(arr, 0, len, tmp.data());
        for (jsize i = 0; i < len; ++i) v[i] = tmp[i] != JNI_FALSE;
    }
    return v;
}

// ------------------------------------------------------------------ object creation

jobject createNativeMesh(JNIEnv* env, const cosmos::MeshData& mesh) {
    jclass cls = env->FindClass("com/abhiproooo/cosmos/app/NativeMesh");
    if (!cls) return nullptr;
    jmethodID init = env->GetMethodID(cls, "<init>", "([F[I)V");
    if (!init) return nullptr;
    jfloatArray vertices = toFloatArray(env, mesh.vertices);
    jintArray indices = toIntArray(env, mesh.indices);
    jobject obj = env->NewObject(cls, init, vertices, indices);
    env->DeleteLocalRef(vertices);
    env->DeleteLocalRef(indices);
    return obj;
}

jobject createNativeStroke(JNIEnv* env, const cosmos::Stroke& s) {
    jclass cls = env->FindClass("com/abhiproooo/cosmos/app/NativeStroke");
    if (!cls) return nullptr;

    // Flatten holes
    std::vector<float> holeX, holeY;
    std::vector<int32_t> holeCounts;
    for (const auto& h : s.holes) {
        holeCounts.push_back(static_cast<int32_t>(h.size()));
        for (const auto& p : h) {
            holeX.push_back(p.position.x);
            holeY.push_back(p.position.y);
        }
    }

    std::vector<float> px(s.points.size()), py(s.points.size()), pz(s.points.size()), pr(s.points.size());
    for (size_t i = 0; i < s.points.size(); ++i) {
        px[i] = s.points[i].position.x;
        py[i] = s.points[i].position.y;
        pz[i] = s.points[i].position.z;
        pr[i] = s.points[i].pressure;
    }

    // Signature: (JI[F[F[F[FZJFI FFZZI[I[F[F)V
    jmethodID init = env->GetMethodID(cls, "<init>",
        "(JI[F[F[F[FZJFIFFZZI[I[F[F)V");
    if (!init) return nullptr;

    jfloatArray pxArr = toFloatArray(env, px);
    jfloatArray pyArr = toFloatArray(env, py);
    jfloatArray pzArr = toFloatArray(env, pz);
    jfloatArray prArr = toFloatArray(env, pr);
    jintArray holeCountsArr = toIntArray(env, holeCounts);
    jfloatArray holeXArr = toFloatArray(env, holeX);
    jfloatArray holeYArr = toFloatArray(env, holeY);

    jobject obj = env->NewObject(cls, init,
        static_cast<jlong>(s.id),
        static_cast<jint>(s.points.size()),
        pxArr, pyArr, pzArr, prArr,
        s.closed ? JNI_TRUE : JNI_FALSE,
        static_cast<jlong>(s.materialId),
        s.settings.width,
        static_cast<jint>(s.settings.colorArgb),
        s.settings.minPressureScale,
        s.settings.opacity,
        s.settings.capRound ? JNI_TRUE : JNI_FALSE,
        s.fillOnly ? JNI_TRUE : JNI_FALSE,
        s.outlineOnly ? JNI_TRUE : JNI_FALSE,
        static_cast<jint>(s.holes.size()),
        holeCountsArr,
        holeXArr,
        holeYArr);

    env->DeleteLocalRef(pxArr);
    env->DeleteLocalRef(pyArr);
    env->DeleteLocalRef(pzArr);
    env->DeleteLocalRef(prArr);
    env->DeleteLocalRef(holeCountsArr);
    env->DeleteLocalRef(holeXArr);
    env->DeleteLocalRef(holeYArr);
    return obj;
}

cosmos::Stroke readNativeStroke(JNIEnv* env, jobject obj) {
    jclass cls = env->GetObjectClass(obj);
    cosmos::Stroke s;

    jfieldID fidId = env->GetFieldID(cls, "id", "J");
    jfieldID fidPointCount = env->GetFieldID(cls, "pointCount", "I");
    jfieldID fidPointsX = env->GetFieldID(cls, "pointsX", "[F");
    jfieldID fidPointsY = env->GetFieldID(cls, "pointsY", "[F");
    jfieldID fidPointsZ = env->GetFieldID(cls, "pointsZ", "[F");
    jfieldID fidPressures = env->GetFieldID(cls, "pressures", "[F");
    jfieldID fidClosed = env->GetFieldID(cls, "closed", "Z");
    jfieldID fidMaterialId = env->GetFieldID(cls, "materialId", "J");
    jfieldID fidWidth = env->GetFieldID(cls, "width", "F");
    jfieldID fidColor = env->GetFieldID(cls, "colorArgb", "I");
    jfieldID fidMinPressure = env->GetFieldID(cls, "minPressureScale", "F");
    jfieldID fidOpacity = env->GetFieldID(cls, "opacity", "F");
    jfieldID fidCapRound = env->GetFieldID(cls, "capRound", "Z");
    jfieldID fidFillOnly = env->GetFieldID(cls, "fillOnly", "Z");
    jfieldID fidOutlineOnly = env->GetFieldID(cls, "outlineOnly", "Z");
    jfieldID fidHoleCount = env->GetFieldID(cls, "holeCount", "I");
    jfieldID fidHoleCounts = env->GetFieldID(cls, "holePointCounts", "[I");
    jfieldID fidHoleX = env->GetFieldID(cls, "holeX", "[F");
    jfieldID fidHoleY = env->GetFieldID(cls, "holeY", "[F");

    s.id = env->GetLongField(obj, fidId);
    jint pointCount = env->GetIntField(obj, fidPointCount);

    jfloatArray pxArr = static_cast<jfloatArray>(env->GetObjectField(obj, fidPointsX));
    jfloatArray pyArr = static_cast<jfloatArray>(env->GetObjectField(obj, fidPointsY));
    jfloatArray pzArr = static_cast<jfloatArray>(env->GetObjectField(obj, fidPointsZ));
    jfloatArray prArr = static_cast<jfloatArray>(env->GetObjectField(obj, fidPressures));

    auto px = fromFloatArray(env, pxArr);
    auto py = fromFloatArray(env, pyArr);
    auto pz = fromFloatArray(env, pzArr);
    auto pr = fromFloatArray(env, prArr);

    s.points.resize(pointCount);
    for (jint i = 0; i < pointCount; ++i) {
        s.points[i] = cosmos::StrokePoint{
            cosmos::Vec3{px[i], py[i], pz[i]},
            pr[i],
        };
    }

    env->DeleteLocalRef(pxArr);
    env->DeleteLocalRef(pyArr);
    env->DeleteLocalRef(pzArr);
    env->DeleteLocalRef(prArr);

    s.closed = env->GetBooleanField(obj, fidClosed);
    s.materialId = env->GetLongField(obj, fidMaterialId);
    s.settings.width = env->GetFloatField(obj, fidWidth);
    s.settings.colorArgb = static_cast<uint32_t>(env->GetIntField(obj, fidColor));
    s.settings.minPressureScale = env->GetFloatField(obj, fidMinPressure);
    s.settings.opacity = env->GetFloatField(obj, fidOpacity);
    s.settings.capRound = env->GetBooleanField(obj, fidCapRound);
    s.fillOnly = env->GetBooleanField(obj, fidFillOnly);
    s.outlineOnly = env->GetBooleanField(obj, fidOutlineOnly);

    jint holeCount = env->GetIntField(obj, fidHoleCount);
    jintArray hcArr = static_cast<jintArray>(env->GetObjectField(obj, fidHoleCounts));
    jfloatArray hxArr = static_cast<jfloatArray>(env->GetObjectField(obj, fidHoleX));
    jfloatArray hyArr = static_cast<jfloatArray>(env->GetObjectField(obj, fidHoleY));

    auto hc = fromIntArray(env, hcArr);
    auto hx = fromFloatArray(env, hxArr);
    auto hy = fromFloatArray(env, hyArr);

    env->DeleteLocalRef(hcArr);
    env->DeleteLocalRef(hxArr);
    env->DeleteLocalRef(hyArr);

    size_t offset = 0;
    for (jint h = 0; h < holeCount; ++h) {
        int32_t cnt = hc[static_cast<size_t>(h)];
        std::vector<cosmos::StrokePoint> hole;
        hole.reserve(cnt);
        for (int32_t k = 0; k < cnt; ++k) {
            hole.push_back(cosmos::StrokePoint{
                cosmos::Vec3{hx[offset + k], hy[offset + k], 0.0f},
                1.0f,
            });
        }
        s.holes.push_back(std::move(hole));
        offset += cnt;
    }

    return s;
}

jobjectArray toNativeStrokeArray(JNIEnv* env, const std::vector<cosmos::Stroke>& strokes) {
    jclass cls = env->FindClass("com/abhiproooo/cosmos/app/NativeStroke");
    if (!cls) return nullptr;
    jobjectArray arr = env->NewObjectArray(static_cast<jsize>(strokes.size()), cls, nullptr);
    if (!arr) return nullptr;
    for (size_t i = 0; i < strokes.size(); ++i) {
        jobject obj = createNativeStroke(env, strokes[i]);
        env->SetObjectArrayElement(arr, static_cast<jsize>(i), obj);
        env->DeleteLocalRef(obj);
    }
    return arr;
}

// ------------------------------------------------------------------ JNI exports

extern "C" {

JNIEXPORT jobject JNICALL
Java_com_abhiproooo_cosmos_app_NativeLib_tessellateRibbon(JNIEnv* env, jobject /*thiz*/,
                                                          jfloatArray px, jfloatArray py, jfloatArray pz,
                                                          jfloatArray pressures,
                                                          jfloat width, jfloat minPressureScale,
                                                          jint colorArgb, jboolean capRound,
                                                          jboolean closed) {
    auto ptsX = fromFloatArray(env, px);
    auto ptsY = fromFloatArray(env, py);
    auto ptsZ = fromFloatArray(env, pz);
    auto pr = fromFloatArray(env, pressures);

    std::vector<cosmos::StrokePoint> pts;
    pts.reserve(ptsX.size());
    for (size_t i = 0; i < ptsX.size(); ++i) {
        pts.push_back(cosmos::StrokePoint{
            cosmos::Vec3{ptsX[i], ptsY[i], ptsZ[i]},
            pr[i],
        });
    }

    cosmos::Stroke s;
    s.points = std::move(pts);
    s.settings.width = width;
    s.settings.minPressureScale = minPressureScale;
    s.settings.colorArgb = static_cast<uint32_t>(colorArgb);
    s.settings.capRound = capRound != JNI_FALSE;
    s.closed = closed != JNI_FALSE;

    return createNativeMesh(env, cosmos::tessellateRibbon(s));
}

JNIEXPORT jobject JNICALL
Java_com_abhiproooo_cosmos_app_NativeLib_tessellateFill(JNIEnv* env, jobject /*thiz*/,
                                                         jfloatArray px, jfloatArray py, jfloatArray pz,
                                                         jint colorArgb,
                                                         jfloatArray holeX, jfloatArray holeY,
                                                         jintArray holePointCounts) {
    auto ptsX = fromFloatArray(env, px);
    auto ptsY = fromFloatArray(env, py);
    auto ptsZ = fromFloatArray(env, pz);

    std::vector<cosmos::StrokePoint> pts;
    pts.reserve(ptsX.size());
    for (size_t i = 0; i < ptsX.size(); ++i) {
        pts.push_back(cosmos::StrokePoint{
            cosmos::Vec3{ptsX[i], ptsY[i], ptsZ[i]},
            1.0f,
        });
    }

    auto hc = fromIntArray(env, holePointCounts);
    auto hx = fromFloatArray(env, holeX);
    auto hy = fromFloatArray(env, holeY);

    std::vector<std::vector<cosmos::StrokePoint>> holes;
    size_t offset = 0;
    for (int32_t cnt : hc) {
        std::vector<cosmos::StrokePoint> hole;
        hole.reserve(cnt);
        for (int32_t k = 0; k < cnt; ++k) {
            hole.push_back(cosmos::StrokePoint{
                cosmos::Vec3{hx[offset + k], hy[offset + k], 0.0f},
                1.0f,
            });
        }
        holes.push_back(std::move(hole));
        offset += cnt;
    }

    return createNativeMesh(env, cosmos::tessellateFill(pts, static_cast<uint32_t>(colorArgb), holes));
}

JNIEXPORT jobject JNICALL
Java_com_abhiproooo_cosmos_app_NativeLib_tessellateStamps(JNIEnv* env, jobject /*thiz*/,
                                                          jfloatArray px, jfloatArray py, jfloatArray pz,
                                                          jint colorArgb, jfloat width, jint lineType) {
    auto ptsX = fromFloatArray(env, px);
    auto ptsY = fromFloatArray(env, py);
    auto ptsZ = fromFloatArray(env, pz);

    std::vector<cosmos::StrokePoint> pts;
    pts.reserve(ptsX.size());
    for (size_t i = 0; i < ptsX.size(); ++i) {
        pts.push_back(cosmos::StrokePoint{
            cosmos::Vec3{ptsX[i], ptsY[i], ptsZ[i]},
            1.0f,
        });
    }

    cosmos::Stroke s;
    s.points = std::move(pts);
    s.settings.width = width;
    s.settings.colorArgb = static_cast<uint32_t>(colorArgb);

    return createNativeMesh(env, cosmos::tessellateStamps(
        s.points, s.settings.colorArgb, s.settings.width,
        static_cast<cosmos::LineType>(lineType)));
}

JNIEXPORT jobjectArray JNICALL
Java_com_abhiproooo_cosmos_app_NativeLib_trim(JNIEnv* env, jobject /*thiz*/,
                                               jlongArray ids, jintArray pointCounts,
                                               jfloatArray px, jfloatArray py, jfloatArray pz,
                                               jfloatArray pressures,
                                               jbooleanArray closed, jlongArray materialIds,
                                               jfloatArray widths, jintArray colors,
                                               jfloatArray minPressureScales, jfloatArray opacities,
                                               jbooleanArray capRounds,
                                               jbooleanArray userLocked,
                                               jfloatArray lassoX, jfloatArray lassoY,
                                               jfloat threshold, jboolean flatCaps) {
    auto idVec = fromLongArray(env, ids);
    auto pcVec = fromIntArray(env, pointCounts);
    auto pxVec = fromFloatArray(env, px);
    auto pyVec = fromFloatArray(env, py);
    auto pzVec = fromFloatArray(env, pz);
    auto prVec = fromFloatArray(env, pressures);
    auto closedVec = fromBooleanArray(env, closed);
    auto matVec = fromLongArray(env, materialIds);
    auto wVec = fromFloatArray(env, widths);
    auto cVec = fromIntArray(env, colors);
    auto mpVec = fromFloatArray(env, minPressureScales);
    auto opVec = fromFloatArray(env, opacities);
    auto crVec = fromBooleanArray(env, capRounds);
    auto ulVec = fromBooleanArray(env, userLocked);
    auto lxVec = fromFloatArray(env, lassoX);
    auto lyVec = fromFloatArray(env, lassoY);

    std::vector<cosmos::Stroke> strokes;
    strokes.reserve(idVec.size());
    size_t offset = 0;
    for (size_t i = 0; i < idVec.size(); ++i) {
        int32_t cnt = pcVec[i];
        cosmos::Stroke s;
        s.id = idVec[i];
        s.points.reserve(cnt);
        for (int32_t k = 0; k < cnt; ++k) {
            s.points.push_back(cosmos::StrokePoint{
                cosmos::Vec3{pxVec[offset + k], pyVec[offset + k], pzVec[offset + k]},
                prVec[offset + k],
            });
        }
        offset += cnt;
        s.closed = closedVec[i];
        s.materialId = matVec[i];
        s.settings.width = wVec[i];
        s.settings.colorArgb = static_cast<uint32_t>(cVec[i]);
        s.settings.minPressureScale = mpVec[i];
        s.settings.opacity = opVec[i];
        s.settings.capRound = crVec[i];
        s.userLocked = ulVec[i];
        strokes.push_back(std::move(s));
    }

    std::vector<cosmos::Vec2> lasso;
    lasso.reserve(lxVec.size());
    for (size_t i = 0; i < lxVec.size(); ++i) {
        lasso.push_back(cosmos::Vec2{lxVec[i], lyVec[i]});
    }

    auto result = cosmos::trim(strokes, lasso, threshold, flatCaps != JNI_FALSE);
    return toNativeStrokeArray(env, result);
}

JNIEXPORT jobjectArray JNICALL
Java_com_abhiproooo_cosmos_app_NativeLib_carve(JNIEnv* env, jobject /*thiz*/,
                                               jlongArray ids, jintArray pointCounts,
                                               jfloatArray px, jfloatArray py, jfloatArray pz,
                                               jfloatArray pressures,
                                               jbooleanArray closed, jlongArray materialIds,
                                               jbooleanArray fillOnly,
                                               jbooleanArray userFillable,
                                               jbooleanArray userOutline,
                                               jbooleanArray userLocked,
                                               jfloatArray lassoX, jfloatArray lassoY) {
    auto idVec = fromLongArray(env, ids);
    auto pcVec = fromIntArray(env, pointCounts);
    auto pxVec = fromFloatArray(env, px);
    auto pyVec = fromFloatArray(env, py);
    auto pzVec = fromFloatArray(env, pz);
    auto prVec = fromFloatArray(env, pressures);
    auto closedVec = fromBooleanArray(env, closed);
    auto matVec = fromLongArray(env, materialIds);
    auto foVec = fromBooleanArray(env, fillOnly);
    auto ufVec = fromBooleanArray(env, userFillable);
    auto uoVec = fromBooleanArray(env, userOutline);
    auto ulVec = fromBooleanArray(env, userLocked);
    auto lxVec = fromFloatArray(env, lassoX);
    auto lyVec = fromFloatArray(env, lassoY);

    std::vector<cosmos::Stroke> strokes;
    strokes.reserve(idVec.size());
    size_t offset = 0;
    for (size_t i = 0; i < idVec.size(); ++i) {
        int32_t cnt = pcVec[i];
        cosmos::Stroke s;
        s.id = idVec[i];
        s.points.reserve(cnt);
        for (int32_t k = 0; k < cnt; ++k) {
            s.points.push_back(cosmos::StrokePoint{
                cosmos::Vec3{pxVec[offset + k], pyVec[offset + k], pzVec[offset + k]},
                prVec[offset + k],
            });
        }
        offset += cnt;
        s.closed = closedVec[i];
        s.materialId = matVec[i];
        s.fillOnly = foVec[i];
        s.userFillable = ufVec[i];
        s.userOutline = uoVec[i];
        s.userLocked = ulVec[i];
        strokes.push_back(std::move(s));
    }

    std::vector<cosmos::Vec2> lasso;
    lasso.reserve(lxVec.size());
    for (size_t i = 0; i < lxVec.size(); ++i) {
        lasso.push_back(cosmos::Vec2{lxVec[i], lyVec[i]});
    }

    auto result = cosmos::carve(strokes, lasso);
    return toNativeStrokeArray(env, result);
}
    auto idVec = fromLongArray(env, ids);
    auto pcVec = fromIntArray(env, pointCounts);
    auto pxVec = fromFloatArray(env, px);
    auto pyVec = fromFloatArray(env, py);
    auto pzVec = fromFloatArray(env, pz);
    auto prVec = fromFloatArray(env, pressures);
    auto closedVec = fromBooleanArray(env, closed);
    auto matVec = fromLongArray(env, materialIds);
    auto wVec = fromFloatArray(env, widths);
    auto cVec = fromIntArray(env, colors);
    auto mpVec = fromFloatArray(env, minPressureScales);
    auto opVec = fromFloatArray(env, opacities);
    auto crVec = fromBooleanArray(env, capRounds);
    auto lxVec = fromFloatArray(env, lassoX);
    auto lyVec = fromFloatArray(env, lassoY);

    std::vector<cosmos::Stroke> strokes;
    strokes.reserve(idVec.size());
    size_t offset = 0;
    for (size_t i = 0; i < idVec.size(); ++i) {
        int32_t cnt = pcVec[i];
        cosmos::Stroke s;
        s.id = idVec[i];
        s.points.reserve(cnt);
        for (int32_t k = 0; k < cnt; ++k) {
            s.points.push_back(cosmos::StrokePoint{
                cosmos::Vec3{pxVec[offset + k], pyVec[offset + k], pzVec[offset + k]},
                prVec[offset + k],
            });
        }
        offset += cnt;
        s.closed = closedVec[i];
        s.materialId = matVec[i];
        s.settings.width = wVec[i];
        s.settings.colorArgb = static_cast<uint32_t>(cVec[i]);
        s.settings.minPressureScale = mpVec[i];
        s.settings.opacity = opVec[i];
        s.settings.capRound = crVec[i];
        strokes.push_back(std::move(s));
    }

    std::vector<cosmos::Vec2> lasso;
    lasso.reserve(lxVec.size());
    for (size_t i = 0; i < lxVec.size(); ++i) {
        lasso.push_back(cosmos::Vec2{lxVec[i], lyVec[i]});
    }

    auto result = cosmos::trim(strokes, lasso, threshold, flatCaps != JNI_FALSE);
    return toNativeStrokeArray(env, result);
}

JNIEXPORT jobjectArray JNICALL
Java_com_abhiproooo_cosmos_app_NativeLib_carve(JNIEnv* env, jobject /*thiz*/,
                                               jlongArray ids, jintArray pointCounts,
                                               jfloatArray px, jfloatArray py, jfloatArray pz,
                                               jfloatArray pressures,
                                               jbooleanArray closed, jlongArray materialIds,
                                               jbooleanArray fillOnly,
                                               jbooleanArray userFillable,
                                               jbooleanArray userOutline,
                                               jbooleanArray userLocked,
                                               jfloatArray lassoX, jfloatArray lassoY) {
    auto idVec = fromLongArray(env, ids);
    auto pcVec = fromIntArray(env, pointCounts);
    auto pxVec = fromFloatArray(env, px);
    auto pyVec = fromFloatArray(env, py);
    auto pzVec = fromFloatArray(env, pz);
    auto prVec = fromFloatArray(env, pressures);
    auto closedVec = fromBooleanArray(env, closed);
    auto matVec = fromLongArray(env, materialIds);
    auto foVec = fromBooleanArray(env, fillOnly);
    auto ufVec = fromBooleanArray(env, userFillable);
    auto uoVec = fromBooleanArray(env, userOutline);
    auto ulVec = fromBooleanArray(env, userLocked);
    auto lxVec = fromFloatArray(env, lassoX);
    auto lyVec = fromFloatArray(env, lassoY);

    std::vector<cosmos::Stroke> strokes;
    strokes.reserve(idVec.size());
    size_t offset = 0;
    for (size_t i = 0; i < idVec.size(); ++i) {
        int32_t cnt = pcVec[i];
        cosmos::Stroke s;
        s.id = idVec[i];
        s.points.reserve(cnt);
        for (int32_t k = 0; k < cnt; ++k) {
            s.points.push_back(cosmos::StrokePoint{
                cosmos::Vec3{pxVec[offset + k], pyVec[offset + k], pzVec[offset + k]},
                prVec[offset + k],
            });
        }
        offset += cnt;
        s.closed = closedVec[i];
        s.materialId = matVec[i];
        s.fillOnly = foVec[i];
        s.userFillable = ufVec[i];
        s.userOutline = uoVec[i];
        s.userLocked = ulVec[i];
        strokes.push_back(std::move(s));
    }

    std::vector<cosmos::Vec2> lasso;
    lasso.reserve(lxVec.size());
    for (size_t i = 0; i < lxVec.size(); ++i) {
        lasso.push_back(cosmos::Vec2{lxVec[i], lyVec[i]});
    }

    auto result = cosmos::carve(strokes, lasso);
    return toNativeStrokeArray(env, result);
}
    auto idVec = fromLongArray(env, ids);
    auto pcVec = fromIntArray(env, pointCounts);
    auto pxVec = fromFloatArray(env, px);
    auto pyVec = fromFloatArray(env, py);
    auto pzVec = fromFloatArray(env, pz);
    auto prVec = fromFloatArray(env, pressures);
    auto closedVec = fromBooleanArray(env, closed);
    auto matVec = fromLongArray(env, materialIds);
    auto foVec = fromBooleanArray(env, fillOnly);
    auto lxVec = fromFloatArray(env, lassoX);
    auto lyVec = fromFloatArray(env, lassoY);

    std::vector<cosmos::Stroke> strokes;
    strokes.reserve(idVec.size());
    size_t offset = 0;
    for (size_t i = 0; i < idVec.size(); ++i) {
        int32_t cnt = pcVec[i];
        cosmos::Stroke s;
        s.id = idVec[i];
        s.points.reserve(cnt);
        for (int32_t k = 0; k < cnt; ++k) {
            s.points.push_back(cosmos::StrokePoint{
                cosmos::Vec3{pxVec[offset + k], pyVec[offset + k], pzVec[offset + k]},
                prVec[offset + k],
            });
        }
        offset += cnt;
        s.closed = closedVec[i];
        s.materialId = matVec[i];
        s.fillOnly = foVec[i];
        strokes.push_back(std::move(s));
    }

    std::vector<cosmos::Vec2> lasso;
    lasso.reserve(lxVec.size());
    for (size_t i = 0; i < lxVec.size(); ++i) {
        lasso.push_back(cosmos::Vec2{lxVec[i], lyVec[i]});
    }

    auto result = cosmos::carve(strokes, lasso);
    return toNativeStrokeArray(env, result);
}

JNIEXPORT jobjectArray JNICALL
Java_com_abhiproooo_cosmos_app_NativeLib_interpolate(JNIEnv* env, jobject /*thiz*/,
                                                     jobjectArray fromArr, jobjectArray toArr,
                                                     jfloat factor, jint flipMode,
                                                     jboolean smooth, jint iterations) {
    jsize fromLen = env->GetArrayLength(fromArr);
    jsize toLen = env->GetArrayLength(toArr);

    std::vector<cosmos::Stroke> fromStrokes, toStrokes;
    fromStrokes.reserve(fromLen);
    toStrokes.reserve(toLen);

    for (jsize i = 0; i < fromLen; ++i) {
        jobject obj = env->GetObjectArrayElement(fromArr, i);
        fromStrokes.push_back(readNativeStroke(env, obj));
        env->DeleteLocalRef(obj);
    }
    for (jsize i = 0; i < toLen; ++i) {
        jobject obj = env->GetObjectArrayElement(toArr, i);
        toStrokes.push_back(readNativeStroke(env, obj));
        env->DeleteLocalRef(obj);
    }

    cosmos::InterpolationSettings settings;
    settings.flipMode = static_cast<cosmos::FlipMode>(flipMode);
    settings.smooth = smooth != JNI_FALSE;
    settings.iterations = iterations;

    auto result = cosmos::interpolate(fromStrokes, toStrokes, factor, settings);
    return toNativeStrokeArray(env, result);
}

} // extern "C"

} // namespace
