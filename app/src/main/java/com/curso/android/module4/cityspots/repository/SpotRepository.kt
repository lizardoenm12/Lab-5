package com.curso.android.module4.cityspots.repository

import android.location.Location
import android.net.Uri
import androidx.camera.core.ImageCapture
import com.curso.android.module4.cityspots.data.dao.SpotDao
import com.curso.android.module4.cityspots.data.entity.SpotEntity
import com.curso.android.module4.cityspots.utils.CameraUtils
import com.curso.android.module4.cityspots.utils.CoordinateValidator
import com.curso.android.module4.cityspots.utils.LocationUtils
import kotlinx.coroutines.flow.Flow
import androidx.camera.core.ImageCaptureException
import com.curso.android.module4.cityspots.repository.CaptureError
import com.curso.android.module4.cityspots.repository.CaptureResult


/**
 * =============================================================================
 * SpotRepository - Capa de Abstracción de Datos
 * =============================================================================
 *
 * CONCEPTO: Repository Pattern
 * El patrón Repository actúa como intermediario entre la capa de datos
 * (Room, APIs, Sensores) y la capa de dominio/presentación (ViewModels).
 *
 * BENEFICIOS:
 * 1. Abstracción: Los ViewModels no conocen las fuentes de datos
 * 2. Single Source of Truth: Un solo punto para obtener datos
 * 3. Desacoplamiento: Fácil cambiar implementaciones (ej: Room → Firebase)
 * 4. Testabilidad: Fácil de mockear para pruebas unitarias
 * 5. Centralización: Lógica de negocio de datos en un solo lugar
 *
 * UNIFICACIÓN DE FUENTES:
 * En este proyecto, el Repository unifica:
 * - Base de Datos Local (Room): Persistencia de spots
 * - Hardware (CameraX): Captura de fotos
 * - Servicios de Ubicación (FusedLocation): Coordenadas GPS
 *
 * ARQUITECTURA:
 * UI (Compose) → ViewModel → Repository → { Room, CameraUtils, LocationUtils }
 *
 * INYECCIÓN DE DEPENDENCIAS
 * -------------------------
 * Este Repository recibe sus dependencias via constructor, en lugar de
 * crearlas internamente. Esto se conoce como "Constructor Injection" y es
 * la forma preferida de DI porque:
 *
 * 1. **Testabilidad**: Puedes inyectar mocks/fakes en tests
 * 2. **Flexibilidad**: Koin decide qué implementación usar
 * 3. **Transparencia**: Las dependencias son explícitas en la firma
 *
 * =============================================================================
 */

class SpotRepository(
    private val spotDao: SpotDao,
    private val cameraUtils: CameraUtils,
    private val locationUtils: LocationUtils,
    private val coordinateValidator: CoordinateValidator
) {

    // =========================================================================
    // ROOM
    // =========================================================================

    fun getAllSpots(): Flow<List<SpotEntity>> = spotDao.getAllSpots()

    suspend fun getSpotById(id: Long): SpotEntity? = spotDao.getSpotById(id)

    suspend fun insertSpot(spot: SpotEntity): Long = spotDao.insertSpot(spot)

    suspend fun getSpotCount(): Int = spotDao.getSpotCount()

    // =========================================================================
    // CAMERA (granular errors)
    // =========================================================================

    suspend fun capturePhoto(imageCapture: ImageCapture): CaptureResult {
        return try {
            val uri = cameraUtils.capturePhoto(imageCapture)
            CaptureResult.Success(uri)
        } catch (e: ImageCaptureException) {
            val error = when (e.imageCaptureError) {
                ImageCapture.ERROR_CAMERA_CLOSED -> CaptureError.CameraClosed
                ImageCapture.ERROR_CAPTURE_FAILED -> CaptureError.HardwareFailure
                ImageCapture.ERROR_FILE_IO -> CaptureError.FileIOError
                else -> CaptureError.Unknown(e.message)
            }
            CaptureResult.Failure(error)
        } catch (e: Exception) {
            CaptureResult.Failure(CaptureError.Unknown(e.message))
        }
    }

    // =========================================================================
    // LOCATION
    // =========================================================================

    suspend fun getCurrentLocation(): Location? {
        return locationUtils.getCurrentLocation()
            ?: locationUtils.getLastLocation()
    }

    fun getLocationUpdates(intervalMs: Long = 5000L) =
        locationUtils.getLocationUpdates(intervalMs)

    // =========================================================================
    // CREATE SPOT (camera + gps + db)
    // =========================================================================

    suspend fun createSpot(imageCapture: ImageCapture): CreateSpotResult {
        // 1) Capture
        val capture = capturePhoto(imageCapture)
        if (capture is CaptureResult.Failure) {
            return CreateSpotResult.PhotoCaptureFailed(capture.error)
        }
        val photoUri = (capture as CaptureResult.Success).uri

        // From here: if anything fails, delete the photo to avoid orphans
        return try {
            // 2) Location
            val location = getCurrentLocation()
            if (location == null) {
                cameraUtils.deleteImage(photoUri)
                return CreateSpotResult.NoLocation
            }

            // 3) Validate
            val validation = coordinateValidator.validate(
                latitude = location.latitude,
                longitude = location.longitude
            )

            if (validation != CoordinateValidator.ValidationResult.Valid) {
                cameraUtils.deleteImage(photoUri)
                val errorMessage = coordinateValidator.getErrorMessage(validation)
                return CreateSpotResult.InvalidCoordinates(errorMessage)
            }

            // 4) Title (ojo: frágil por concurrencia, pero sirve para el lab)
            val spotNumber = getSpotCount() + 1
            val title = "Spot #$spotNumber"

            // 5) Save
            val spot = SpotEntity(
                imageUri = photoUri.toString(),
                latitude = location.latitude,
                longitude = location.longitude,
                title = title
            )

            val id = insertSpot(spot)
            CreateSpotResult.Success(spot.copy(id = id))

        } catch (e: Exception) {
            cameraUtils.deleteImage(photoUri)
            CreateSpotResult.UnknownError(e.message ?: "Unknown error")
        }
    }

    // =========================================================================
    // DELETE SPOT (db + file)
    // =========================================================================

    suspend fun deleteSpot(spot: SpotEntity): Boolean {
        spotDao.deleteSpot(spot.id)
        val deleted = cameraUtils.deleteImage(Uri.parse(spot.imageUri))
        return deleted
    }
}