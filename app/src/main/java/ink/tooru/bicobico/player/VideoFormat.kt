package ink.tooru.bicobico.player

internal enum class Projection(val label: String) { FLAT("非 VR"), HALF("VR 180°"), FULL("VR 360°") }
internal enum class Packing(val label: String) {
    MONO("2D"), LR("3D 左右"), HALF_LR("3D 左右半幅"), HALF_TB("3D 上下半幅"), TB("3D 上下"),
    YOUTUBE("YouTube"), YOUTUBE_LR("YouTube 左右")
}

internal data class VideoFormat(val projection: Projection = Projection.FLAT, val packing: Packing = Packing.MONO) {
    val vr get() = projection != Projection.FLAT
    val split get() = packing != Packing.MONO && packing != Packing.YOUTUBE
    val render get() = vr || split
    val layouts get() = if (projection == Projection.FULL) listOf(Packing.MONO,Packing.LR,Packing.TB,Packing.YOUTUBE,Packing.YOUTUBE_LR)
        else if (vr) listOf(Packing.MONO,Packing.LR,Packing.TB)
        else listOf(Packing.MONO,Packing.LR,Packing.HALF_LR,Packing.HALF_TB)

    fun project(next: Projection): VideoFormat {
        val result = copy(projection = next)
        return if (packing in result.layouts) result else result.copy(packing = when (packing) {
            Packing.YOUTUBE -> Packing.MONO
            Packing.HALF_LR, Packing.YOUTUBE_LR -> Packing.LR
            Packing.TB -> Packing.HALF_TB
            else -> Packing.TB
        })
    }

    fun aspect(raw: Float) = when {
        vr -> 16f/9f
        packing == Packing.LR -> raw/2
        else -> raw
    }

    companion object {
        fun default(marked: Boolean) = VideoFormat(if (marked) Projection.FULL else Projection.FLAT)
    }
}

internal enum class ViewingPosture(val label: String, val elevation: Float) {
    SITTING("坐立",0f), RECLINING("斜躺",45f), LYING("平躺",90f), PRONE("俯卧",-90f)
}

internal data class ViewAngle(val yaw: Float = 0f, val pitch: Float = 0f, val zoom: Float = 1f,
                              val effect: Boolean = true, val separation: Float = 0f,
                              val heading: Float = 0f, val elevation: Float = 0f) {
    fun orient(posture: ViewingPosture) = copy(elevation = posture.elevation)

    fun drag(projection: Projection, dx: Float, dy: Float): ViewAngle {
        val x = yaw - dx * 100f / zoom
        return copy(yaw = if (projection == Projection.FULL) x % 360f else x.coerceIn(-90f,90f),
            pitch = (pitch + dy * 70f / zoom).coerceIn(-89f,89f))
    }
}

// Each output eye gets its own perspective ray. Source UVs are bottom-up before the OES transform.
internal const val FORMAT_FRAGMENT = """
    #extension GL_OES_EGL_image_external : require
    precision highp float;
    uniform highp samplerExternalOES video;
    uniform mat4 matrix;
    uniform vec4 camera;
    uniform vec3 layoutInfo;
    uniform vec3 adjustments;
    varying vec2 uv;
    // Equi-angular cubemap, top row L/F/R and rotated lower row D/B/U.
    vec2 eac(vec3 d) {
        vec3 a = abs(d);
        vec2 face, t;
        if (a.y >= max(a.x,a.z)) {
            face = vec2(d.y>0.?2.:0.,1.);
            t = vec2(sign(d.y)*d.z,-d.x)/a.y;
        } else if (a.x >= a.z) {
            face = vec2(d.x>0.?2.:0.,0.);
            t = vec2(-sign(d.x)*d.z,-d.y)/a.x;
        } else if (d.z < 0.) {
            face = vec2(1.,1.);
            t = vec2(d.y,-d.x)/a.z;
        } else {
            face = vec2(1.,0.);
            t = vec2(d.x,-d.y)/a.z;
        }
        vec2 tile = .5 + atan(t)*.63661977;
        vec2 coord = (face+clamp(tile,.001,.999))/vec2(3.,2.);
        return vec2(coord.x,1.-coord.y);
    }
    $STEREO_COLOR_GLSL
    void main() {
        float eye = step(.5,uv.x);
        vec2 q = layoutInfo.y == 0. ? uv : vec2(fract(uv.x*2.),uv.y);
        if (adjustments.x < .5) eye = 0.;
        else if (layoutInfo.y > .5) q.x += (eye-.5)*adjustments.y;
        if (layoutInfo.x > 0.) {
            vec3 ray;
            if (camera.w < 0.) {
                // Full Space uses the sphere's UV instead of a perspective window.
                float az = (q.x-.5)*6.28318531-camera.x;
                float el = (q.y-.5)*3.14159265;
                ray = vec3(sin(az)*cos(el),sin(el),cos(az)*cos(el));
                // Inverse pitch after yaw keeps the whole hemisphere aligned with the viewer.
                float c=cos(camera.y), s=sin(camera.y);
                ray.yz = mat2(c,s,-s,c)*ray.yz;
                if (layoutInfo.x < 6.) {
                    if (ray.z < 0.) { gl_FragColor=vec4(0.,0.,0.,1.); return; }
                    ray = normalize(vec3(ray.xy,ray.z*camera.z));
                } else {
                    // Stereographic zoom fixes the rear seam and both ends of the viewing axis.
                    float a = 1.+ray.z, b = 1.-ray.z, z = camera.z;
                    ray = vec3(2.*z*ray.xy,z*z*a-b)/(z*z*a+b);
                }
            } else {
                vec2 p = (q*2.-1.)*vec2(1.,1./camera.w)/camera.z;
                ray = normalize(vec3(p,1.));
                float c=cos(camera.y), s=sin(camera.y);
                ray.yz = mat2(c,-s,s,c)*ray.yz;
            }
            float longitude = atan(ray.x,ray.z)+(camera.w < 0. ? 0. : camera.x);
            if (adjustments.z > .5) {
                float r = length(ray.xz);
                q = eac(vec3(sin(longitude)*r,ray.y,cos(longitude)*r));
            } else {
                q.x = longitude/layoutInfo.x+.5;
                if (layoutInfo.x > 6.) q.x = fract(q.x);
                else if (q.x < 0. || q.x > 1.) { gl_FragColor=vec4(0.,0.,0.,1.); return; }
                q.y = asin(clamp(ray.y,-1.,1.))/3.14159265+.5;
            }
        }
        q=clamp(q,.0005,.9995);
        if (layoutInfo.z > .5) eye = 1.-eye;
        if (layoutInfo.y == 1.) q.x = (eye+q.x)*.5;
        if (layoutInfo.y == 2.) q.y = (1.-eye+q.y)*.5;
        vec3 rgb = texture2D(video,(matrix*vec4(q,0.,1.)).xy).rgb;
        gl_FragColor=vec4(toStereoSdr(rgb),1.);
    }
"""
