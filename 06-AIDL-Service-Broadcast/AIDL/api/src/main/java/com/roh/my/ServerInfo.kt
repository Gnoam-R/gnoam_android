package com.roh.my

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

@Parcelize
data class ServerInfo(
    val pid: Int,
    val packageName: String,
) : Parcelable
