package com.curso.android.module4.cityspots.repository

import com.curso.android.module4.cityspots.data.entity.SpotEntity

sealed class CreateSpotResult {
    data class Success(val spot: SpotEntity) : CreateSpotResult()
    data object NoLocation : CreateSpotResult()
    data class InvalidCoordinates(val message: String) : CreateSpotResult()

    data class PhotoCaptureFailed(val error: CaptureError) : CreateSpotResult()
    data class UnknownError(val message: String) : CreateSpotResult()

}