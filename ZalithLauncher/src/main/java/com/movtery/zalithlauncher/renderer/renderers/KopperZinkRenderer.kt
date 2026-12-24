package com.movtery.zalithlauncher.renderer.renderers

import com.movtery.zalithlauncher.renderer.RendererInterface
import com.movtery.zalithlauncher.utils.path.PathManager

/**
 * Zink drawing straight to the window through Vulkan, instead of going through OSMesa.
 * Ported from ZalithLauncher 2
 */
class KopperZinkRenderer : RendererInterface {
    // The "opengles3" prefix selects the EGL bridge, "desktopgl" makes it ask for desktop OpenGL
    override fun getRendererId(): String = "opengles3_desktopgl_zink_kopper"

    override fun getUniqueIdentifier(): String = "7c1f4a92-5d0e-4b8a-9e63-2a8d1f6b4c35"

    override fun getRendererName(): String = "Kopper Zink"

    override fun getRendererEnv(): Lazy<Map<String, String>> = lazy {
        mapOf(
            "LIBGL_ES" to "3",
            "MESA_LOADER_DRIVER_OVERRIDE" to "zink",
            "MESA_GL_VERSION_OVERRIDE" to "4.6",
            "MESA_GLSL_VERSION_OVERRIDE" to "460",
            "MESA_GLSL_CACHE_DIR" to PathManager.DIR_CACHE.absolutePath,
            "force_glsl_extensions_warn" to "true",
            "allow_higher_compat_version" to "true",
            "allow_glsl_extension_directive_midshader" to "true"
        )
    }

    override fun getDlopenLibrary(): Lazy<List<String>> = lazy { emptyList() }

    override fun getRendererLibrary(): String = "libglxshim.so"

    override fun getRendererEGL(): String = "libEGL_mesa.so"
}
