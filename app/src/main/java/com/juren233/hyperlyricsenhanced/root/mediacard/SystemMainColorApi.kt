package com.juren233.hyperlyricsenhanced.root.mediacard

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import java.lang.reflect.Method

/**
 * 系统界面「动态流光」的取主色：先用 com.miui.utils.DrawableUtils.drawable2Bitmap 把封面转成位图，
 * 再交给 miuix.mipalette.MiPalette.getMainColorHCT（原生方法，库 libMiMainColor）。
 * 注入端用宿主的类加载器，App 里的媒体卡片预览用 createPackageContext 拿到的系统界面类加载器，两边走同一份调用。
 */
internal class SystemMainColorApi private constructor(
    private val drawableToBitmapMethod: Method,
    private val getMainColorMethod: Method
) {
    fun mainColor(drawable: Drawable): Int {
        val bitmap = if (drawableToBitmapMethod.parameterCount == 1) {
            drawableToBitmapMethod.invoke(null, drawable) as Bitmap
        } else {
            val width = drawable.intrinsicWidth.coerceAtLeast(1)
            val height = drawable.intrinsicHeight.coerceAtLeast(1)
            drawableToBitmapMethod.invoke(null, drawable, width, height) as Bitmap
        }
        return getMainColorMethod.invoke(null, bitmap) as Int
    }

    companion object {
        fun create(classLoader: ClassLoader): SystemMainColorApi {
            val drawableUtils = classLoader.loadClass("com.miui.utils.DrawableUtils")
            val drawableToBitmap = drawableUtils.declaredMethods
                .firstOrNull { method ->
                    method.name == "drawable2Bitmap" &&
                        method.returnType == Bitmap::class.java &&
                        method.parameterTypes.contentEquals(
                            arrayOf(
                                Drawable::class.java,
                                Int::class.javaPrimitiveType,
                                Int::class.javaPrimitiveType
                            )
                        )
                }
                ?: drawableUtils.declaredMethods.firstOrNull { method ->
                    method.name == "drawable2Bitmap" &&
                        method.returnType == Bitmap::class.java &&
                        method.parameterTypes.contentEquals(arrayOf(Drawable::class.java))
                }
                ?.apply { isAccessible = true }
                ?: error("No compatible DrawableUtils.drawable2Bitmap method")

            val miPalette = classLoader.loadClass("miuix.mipalette.MiPalette")
            miPalette.declaredMethods.firstOrNull { method ->
                method.name == "init" && method.parameterCount == 0
            }?.apply { isAccessible = true }?.invoke(null)
            val getMainColor = miPalette.getDeclaredMethod(
                "getMainColorHCT",
                Bitmap::class.java
            ).apply { isAccessible = true }
            return SystemMainColorApi(drawableToBitmap, getMainColor)
        }
    }
}
