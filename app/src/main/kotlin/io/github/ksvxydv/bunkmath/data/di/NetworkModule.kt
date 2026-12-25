package io.github.ksvxydv.bunkmath.data.di

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.ksvxydv.bunkmath.data.ai.AndroidMediaPreprocessor
import io.github.ksvxydv.bunkmath.data.ai.TimetableMediaPreprocessor
import io.github.ksvxydv.bunkmath.data.scan.image.AndroidImageRasterizer
import io.github.ksvxydv.bunkmath.data.scan.image.LocalImageRasterizer
import io.github.ksvxydv.bunkmath.data.scan.image.MlKitOcrSource
import io.github.ksvxydv.bunkmath.data.scan.pdf.PdfBoxGeometrySource
import io.github.ksvxydv.bunkmath.data.scan.remote.ByokKeyStore
import io.github.ksvxydv.bunkmath.data.scan.remote.EncryptedByokKeyStore
import io.github.ksvxydv.bunkmath.data.scan.remote.OkHttpScannerClient
import io.github.ksvxydv.bunkmath.data.scan.remote.ScannerClient
import io.github.ksvxydv.bunkmath.data.scan.session.FileScanSessionStore
import io.github.ksvxydv.bunkmath.data.scan.session.ScanSessionStore
import io.github.ksvxydv.bunkmath.domain.scan.geometry.PdfGeometrySource
import io.github.ksvxydv.bunkmath.domain.scan.image.CellOcrSource
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15L, TimeUnit.SECONDS)
        .readTimeout(100L, TimeUnit.SECONDS)
        .writeTimeout(60L, TimeUnit.SECONDS)
        .callTimeout(120L, TimeUnit.SECONDS)
        .build()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class ScannerBindingsModule {

    @Binds
    @Singleton
    abstract fun bindScannerClient(
        impl: OkHttpScannerClient,
    ): ScannerClient

    @Binds
    @Singleton
    abstract fun bindByokKeyStore(
        impl: EncryptedByokKeyStore,
    ): ByokKeyStore

    @Binds
    @Singleton
    abstract fun bindTimetableMediaPreprocessor(
        impl: AndroidMediaPreprocessor,
    ): TimetableMediaPreprocessor

    @Binds
    @Singleton
    abstract fun bindPdfGeometrySource(
        impl: PdfBoxGeometrySource,
    ): PdfGeometrySource

    @Binds
    @Singleton
    abstract fun bindScanSessionStore(
        impl: FileScanSessionStore,
    ): ScanSessionStore

    @Binds
    @Singleton
    abstract fun bindCellOcrSource(
        impl: MlKitOcrSource,
    ): CellOcrSource

    @Binds
    @Singleton
    abstract fun bindLocalImageRasterizer(
        impl: AndroidImageRasterizer,
    ): LocalImageRasterizer
}
