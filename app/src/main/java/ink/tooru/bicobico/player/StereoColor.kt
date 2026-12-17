package ink.tooru.bicobico.player

import android.hardware.DataSpace
import androidx.media3.common.C

// The decoder may already have tone-mapped the source. Prefer the actual output frame.
internal fun stereoTransfer(dataSpace: Int, source: Int?): Int {
    // Legacy JFIF, BT.601, BT.709 and sRGB tags have no packed transfer bits.
    if (dataSpace in 0x101..0x104 || dataSpace in 0x200..0x201) return 0
    return when (DataSpace.getTransfer(dataSpace)) {
        DataSpace.TRANSFER_ST2084 -> 1
        DataSpace.TRANSFER_HLG -> 2
        DataSpace.TRANSFER_UNSPECIFIED -> when (source) {
            C.COLOR_TRANSFER_ST2084 -> 1
            C.COLOR_TRANSFER_HLG -> 2
            else -> 0
        }
        else -> 0
    }
}

// The side-by-side EGL window and the depth estimator both consume SDR RGB.
internal const val STEREO_COLOR_GLSL = """
    uniform int hdrTransfer;
    vec3 toStereoSdr(vec3 signal) {
        if (hdrTransfer == 0) return signal;
        vec3 v = clamp(signal, 0.0, 1.0);
        vec3 nits;
        if (hdrTransfer == 1) {
            // ST 2084 EOTF, absolute luminance.
            vec3 p = pow(v, vec3(32.0 / 2523.0));
            nits = 10000.0 * pow(max(p - 3424.0/4096.0, 0.0) /
                (2413.0/128.0 - (2392.0/128.0)*p), vec3(16384.0/2610.0));
        } else {
            // Inverse HLG OETF and reference 1000-nit display OOTF.
            vec3 scene = mix(v*v/3.0, (exp((v-0.55991073)/0.17883277)+0.28466892)/12.0,
                step(vec3(0.5),v));
            nits = 1000.0 * scene * pow(dot(scene,vec3(0.2627,0.6780,0.0593)),0.2);
        }
        // Linear BT.2020 to BT.709. Roll off highlights with one gain for all channels.
        vec3 rgb = max(mat3(1.6605,-0.1246,-0.0182,
                            -0.5876,1.1329,-0.1006,
                            -0.0729,-0.0083,1.1188) * nits, 0.0) / 203.0;
        float peak = max(rgb.r,max(rgb.g,rgb.b));
        if (peak > 0.5) rgb *= (1.0 - 0.25/peak)/peak;
        return mix(12.92*rgb,1.055*pow(rgb,vec3(1.0/2.4))-0.055,step(vec3(0.0031308),rgb));
    }
"""
