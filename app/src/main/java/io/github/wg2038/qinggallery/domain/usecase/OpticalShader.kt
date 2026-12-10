package io.github.wg2038.qinggallery.domain.usecase

import android.graphics.RenderEffect
import android.graphics.RuntimeShader

/**
 * One optical pipeline expressed three times — AGSL for previews, GLSL ES for
 * Media3 export, and the CPU row passes in ImageEditorRenderer for stills and
 * frame extraction. The stage order and formulas must stay identical:
 *
 * 1. cos^4-style vignette multiplied into RGB *before* the colour matrix, so
 *    edges keep their colour density instead of greying out.
 * 2. The preset/adjustment colour matrix (uniform mat4, GL column-major).
 * 3. Nonlinear tone rolloff by luma: highlights compressed toward white,
 *    shadows lifted and tinted.
 * 4. Midtone-weighted silver-halide grain: pure black protected, bell weight
 *    around mid-grey, optional independent chroma noise on R/B.
 */
object OpticalShader {

    const val AGSL_SHADER: String = """
uniform shader uContent;
uniform mat4 uColorMatrix;
uniform vec2 uSize;
uniform float uVigStrength;
uniform float uVigMidpoint;
uniform float uHlRolloff;
uniform float uShLift;
uniform vec3 uShTint;
uniform float uGrainIntensity;
uniform float uGrainSize;
uniform float uGrainChroma;

float opticalHash(vec2 p) {
  return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453123);
}

half4 main(float2 coord) {
  vec2 uv = coord / uSize;
  float aspect = uSize.x / uSize.y;
  vec2 centered = (uv - 0.5) * 2.0;
  centered.x *= aspect;
  float r = length(centered) / length(vec2(aspect, 1.0));
  float falloff = smoothstep(uVigMidpoint, 1.0, r);
  float vignetteFactor = 1.0 - uVigStrength * pow(max(falloff, 0.0001), 2.2);

  half4 src = uContent.eval(coord);
  vec3 rgb = src.rgb * vignetteFactor;
  rgb = (uColorMatrix * vec4(rgb, 1.0)).rgb;

  float luma = dot(rgb, vec3(0.2126, 0.7152, 0.0722));
  float hlMask = smoothstep(0.65, 1.0, luma);
  rgb *= 1.0 + uHlRolloff * hlMask;
  float shMask = 1.0 - smoothstep(0.0, 0.30, luma);
  rgb += (vec3(uShLift) + uShTint) * shMask;

  float grainLuma = dot(rgb, vec3(0.2126, 0.7152, 0.0722));
  float blackMask = smoothstep(0.0, 0.03, grainLuma);
  float grainDelta = (grainLuma - 0.48) / 0.32;
  float midWeight = exp(-grainDelta * grainDelta);
  float effGrain = uGrainIntensity * blackMask * midWeight;
  vec2 block = floor(coord / max(uGrainSize, 0.001));
  float g = opticalHash(block);
  float nr = mix(g, opticalHash(block + vec2(3.7, 9.1)), uGrainChroma);
  float nb = mix(g, opticalHash(block + vec2(19.19, 7.13)), uGrainChroma);
  rgb += (vec3(nr, g, nb) - 0.5) * 2.0 * effGrain;

  rgb = clamp(rgb, 0.0, 1.0);
  return half4(rgb.r, rgb.g, rgb.b, src.a);
}
"""

    const val GLSL_VERTEX_SHADER: String = """
#version 100
attribute vec4 aFramePosition;
uniform mat4 uTransformationMatrix;
uniform mat4 uTexTransformationMatrix;
varying vec2 vTexSamplingCoord;
void main() {
  gl_Position = uTransformationMatrix * aFramePosition;
  vec4 texturePosition = vec4(aFramePosition.x * 0.5 + 0.5,
                              aFramePosition.y * 0.5 + 0.5, 0.0, 1.0);
  vTexSamplingCoord = (uTexTransformationMatrix * texturePosition).xy;
}
"""

    const val GLSL_FRAGMENT_SHADER: String = """
precision mediump float;
uniform sampler2D uTexSampler;
uniform mat4 uColorMatrix;
uniform vec2 uInputSize;
uniform float uVigStrength;
uniform float uVigMidpoint;
uniform float uHlRolloff;
uniform float uShLift;
uniform vec3 uShTint;
uniform float uGrainIntensity;
uniform float uGrainSize;
uniform float uGrainChroma;
uniform float uTime;
varying vec2 vTexSamplingCoord;

float opticalHash(vec2 p) {
  return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453123);
}

void main() {
  vec2 uv = vTexSamplingCoord;
  float aspect = uInputSize.x / max(uInputSize.y, 1.0);
  vec2 centered = (uv - 0.5) * 2.0;
  centered.x *= aspect;
  float r = length(centered) / length(vec2(aspect, 1.0));
  float falloff = smoothstep(uVigMidpoint, 1.0, r);
  float vignetteFactor = 1.0 - uVigStrength * pow(max(falloff, 0.0001), 2.2);

  vec4 src = texture2D(uTexSampler, uv);
  vec3 rgb = src.rgb * vignetteFactor;
  rgb = (uColorMatrix * vec4(rgb, 1.0)).rgb;

  float luma = dot(rgb, vec3(0.2126, 0.7152, 0.0722));
  float hlMask = smoothstep(0.65, 1.0, luma);
  rgb *= 1.0 + uHlRolloff * hlMask;
  float shMask = 1.0 - smoothstep(0.0, 0.30, luma);
  rgb += (vec3(uShLift) + uShTint) * shMask;

  float grainLuma = dot(rgb, vec3(0.2126, 0.7152, 0.0722));
  float blackMask = smoothstep(0.0, 0.03, grainLuma);
  float grainDelta = (grainLuma - 0.48) / 0.32;
  float midWeight = exp(-grainDelta * grainDelta);
  float effGrain = uGrainIntensity * blackMask * midWeight;
  vec2 frameSeed = vec2(floor(uTime * 24.0) * 17.0, floor(uTime * 24.0) * 29.0);
  vec2 block = floor(uv * uInputSize / max(uGrainSize, 0.001)) + frameSeed;
  float g = opticalHash(block);
  float nr = mix(g, opticalHash(block + vec2(3.7, 9.1)), uGrainChroma);
  float nb = mix(g, opticalHash(block + vec2(19.19, 7.13)), uGrainChroma);
  rgb += (vec3(nr, g, nb) - 0.5) * 2.0 * effGrain;

  gl_FragColor = vec4(clamp(rgb, 0.0, 1.0), src.a);
}
"""

    /**
     * Builds the AGSL preview effect for a still (Compose graphicsLayer) or a
     * TextureView. [spec] must already be intensity-scaled; [widthPx] /
     * [heightPx] are the layer size in pixels and only their aspect and the
     * grain block scale depend on them.
     */
    fun createPreviewRenderEffect(
        colorMatrix4x5: FloatArray,
        spec: EditorFilterSpec,
        widthPx: Float,
        heightPx: Float,
    ): RenderEffect {
        val shader = RuntimeShader(AGSL_SHADER)
        shader.setFloatUniform(
            "uColorMatrix",
            ImageEditorMath.colorMatrix4x5ToGlColumnMajor4x4(colorMatrix4x5),
        )
        shader.setFloatUniform(
            "uSize",
            widthPx.coerceAtLeast(1f),
            heightPx.coerceAtLeast(1f),
        )
        shader.setFloatUniform("uVigStrength", spec.vigStrength)
        shader.setFloatUniform("uVigMidpoint", spec.vigMidpoint)
        shader.setFloatUniform("uHlRolloff", spec.hlRolloff)
        shader.setFloatUniform("uShLift", spec.shLift)
        shader.setFloatUniform("uShTint", spec.tintR, spec.tintG, spec.tintB)
        shader.setFloatUniform("uGrainIntensity", spec.grainIntensity)
        shader.setFloatUniform("uGrainSize", spec.grainSizePx.coerceAtLeast(0.001f))
        shader.setFloatUniform("uGrainChroma", spec.grainChroma)
        return RenderEffect.createRuntimeShaderEffect(shader, "uContent")
    }
}
