package com.samsung.android.sdk.penremote

import android.os.Parcel
import android.os.Parcelable

/** Event parcel sent by Samsung's S Pen remote service: timestamp + float values. */
class SpenEvent(val timeStamp: Long, val values: FloatArray) : Parcelable {

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeLong(timeStamp)
        parcel.writeFloatArray(values)
    }

    override fun describeContents(): Int = 0

    companion object CREATOR : Parcelable.Creator<SpenEvent> {
        override fun createFromParcel(parcel: Parcel): SpenEvent {
            val ts = parcel.readLong()
            val declared = parcel.readInt()
            // Read defensively: whatever floats are actually there (max 16)
            val out = ArrayList<Float>()
            while (parcel.dataAvail() >= 4 && out.size < maxOf(declared + 1, 0).coerceAtMost(16)) {
                out.add(parcel.readFloat())
            }
            return SpenEvent(ts, out.toFloatArray())
        }

        override fun newArray(size: Int): Array<SpenEvent?> = arrayOfNulls(size)
    }
}
