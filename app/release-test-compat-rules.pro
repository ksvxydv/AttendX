# Applied to the release APK only when -Pbunkmath.testBuildType=release is set so
# AndroidJUnitRunner and androidx.test runtime dependencies can resolve shared
# Kotlin/Coroutines/Tracing facades without disabling R8 minification of BunkMath code.
-keep class androidx.tracing.** { *; }
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keep class androidx.test.** { *; }
-keep class dagger.hilt.EntryPoints { *; }
-keep class dagger.hilt.android.EntryPointAccessors { *; }
-keep class io.github.ksvxydv.bunkmath.platform.widget.WidgetSnapshotLoader { *; }
-keep class io.github.ksvxydv.bunkmath.platform.widget.WidgetSnapshot { *; }
-keep class io.github.ksvxydv.bunkmath.data.scan.pdf.PdfBoxGeometrySource { *; }
-keep class io.github.ksvxydv.bunkmath.data.scan.image.** { *; }
-keep class io.github.ksvxydv.bunkmath.domain.scan.image.** { *; }
-keep class io.github.ksvxydv.bunkmath.domain.scan.geometry.** { *; }
-keep class io.github.ksvxydv.bunkmath.domain.scan.engine.DeterministicTimetableParser { *; }
-keep class io.github.ksvxydv.bunkmath.domain.scan.engine.ChartParseResult { *; }
-keep class io.github.ksvxydv.bunkmath.domain.scan.engine.PositionedBlock { *; }
-keep class io.github.ksvxydv.bunkmath.domain.scan.engine.SectionFilter { *; }
-keep class io.github.ksvxydv.bunkmath.domain.scan.engine.DocumentVocabulary { *; }
-keep class io.github.ksvxydv.bunkmath.domain.scan.ParsedBlock { *; }
-keep class io.github.ksvxydv.bunkmath.domain.scan.ColumnModel { *; }
-keep class io.github.ksvxydv.bunkmath.domain.scan.ColumnKind { *; }
-keep class io.github.ksvxydv.bunkmath.domain.scan.Confidence { *; }
-keep class io.github.ksvxydv.bunkmath.domain.scan.ScanFlag { *; }
-keep class io.github.ksvxydv.bunkmath.domain.scan.ScanResult { *; }
-keep class io.github.ksvxydv.bunkmath.domain.scan.ScanWarning { *; }
-keep class io.github.ksvxydv.bunkmath.domain.scan.ParsedSlot { *; }
-keep class io.github.ksvxydv.bunkmath.domain.model.ComponentType { *; }
