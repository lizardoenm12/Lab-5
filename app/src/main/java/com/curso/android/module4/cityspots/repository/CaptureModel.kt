package com.curso.android.module4.cityspots.repository

import android.net.Uri

sealed class CaptureError {
    data object CameraClosed : CaptureError()
    data object HardwareFailure : CaptureError()
    data object FileIOError : CaptureError()
    data class Unknown(val message: String? = null) : CaptureError()
}

sealed class CaptureResult {
    data class Success(val uri: Uri) : CaptureResult()
    data class Failure(val error: CaptureError) : CaptureResult()
}