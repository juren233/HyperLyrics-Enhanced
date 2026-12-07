/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.common.bridge

import android.os.Parcel
import android.os.ResultReceiver

/**
 * A [ResultReceiver] subclass cannot be unparcelled in another process; sending a plain one
 * that forwards to it keeps only the framework class on the wire.
 */
internal fun ResultReceiver.forIpc(): ResultReceiver {
    val parcel = Parcel.obtain()
    return try {
        writeToParcel(parcel, 0)
        parcel.setDataPosition(0)
        ResultReceiver.CREATOR.createFromParcel(parcel)
    } finally {
        parcel.recycle()
    }
}
