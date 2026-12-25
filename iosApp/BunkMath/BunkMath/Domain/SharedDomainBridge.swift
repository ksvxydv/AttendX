import BunkMathShared
import Foundation

/// Swift-friendly mirror of Kotlin `AttendanceStanding`.
nonisolated enum StandingSnapshot: Equatable {
    case noClasses
    case safe(canSkipUnits: Int64)
    case mustAttend(mustAttendUnits: Int64)
    case impossibleToRecover

    var title: String {
        switch self {
        case .noClasses:
            return "No classes logged"
        case .safe(let buffer):
            if buffer == 0 { return "On the edge" }
            return "Can skip \(buffer) \(buffer == 1 ? "class" : "classes")"
        case .mustAttend(let needed):
            return "Must attend \(needed) \(needed == 1 ? "class" : "classes")"
        case .impossibleToRecover:
            return "Target unreachable"
        }
    }

    var badgeLabel: String {
        switch self {
        case .noClasses: "Pending"
        case .safe: "On Track"
        case .mustAttend: "Recovery"
        case .impossibleToRecover: "Critical"
        }
    }

    init(kotlinStanding: any AttendanceStanding) {
        switch kotlinStanding {
        case let safe as AttendanceStandingSafe:
            self = .safe(canSkipUnits: safe.canSkipUnits)
        case let mustAttend as AttendanceStandingMustAttend:
            self = .mustAttend(mustAttendUnits: mustAttend.mustAttendUnits)
        case is AttendanceStandingImpossibleToRecover:
            self = .impossibleToRecover
        default:
            self = .noClasses
        }
    }
}

/// Immutable Swift snapshot produced directly by `:shared`'s `AttendanceCalculator`.
nonisolated struct AttendanceSnapshot: Equatable {
    let presentUnits: Int64
    let absentUnits: Int64
    let totalCountedUnits: Int64
    let excusedUnits: Int64
    let cancelledUnits: Int64
    let targetPercent: Int
    let percentageHundredths: Int?
    let formattedPercentage: String
    let isOnTrack: Bool
    let standing: StandingSnapshot

    var progressFraction: Double {
        guard let hundredths = percentageHundredths else { return 0 }
        return Double(hundredths) / 10_000.0
    }

    var attendedOverTotalLabel: String {
        "\(presentUnits) / \(totalCountedUnits)"
    }

    init(summary: AttendanceSummary) {
        self.presentUnits = summary.presentUnits
        self.absentUnits = summary.absentUnits
        self.totalCountedUnits = summary.totalCountedUnits
        self.excusedUnits = summary.excusedUnits
        self.cancelledUnits = summary.cancelledUnits
        self.targetPercent = Int(summary.targetPercent)
        self.percentageHundredths = summary.percentageHundredths?.intValue
        self.formattedPercentage = PercentFormatter.shared.format(
            hundredths: summary.percentageHundredths,
            placeholder: "—"
        )
        self.isOnTrack = summary.isOnTrack
        self.standing = StandingSnapshot(kotlinStanding: summary.standing)
    }
}

/// Immutable Swift snapshot produced directly by `:shared`'s `AttendanceSimulator`.
nonisolated struct SimulationSnapshot: Equatable {
    let current: AttendanceSnapshot
    let simulated: AttendanceSnapshot
    let attendClasses: Int
    let skipClasses: Int
    let unitsPerClass: Int
    let deltaHundredths: Int?
    let deltaFormatted: String
    let bufferRemainingUnits: Int64
    let recoveryNeededUnits: Int64
    let isPossibleToRecover: Bool

    init(result: WhatIfSimulationResult) {
        self.current = AttendanceSnapshot(summary: result.current)
        self.simulated = AttendanceSnapshot(summary: result.simulated)
        self.attendClasses = Int(result.attendClasses)
        self.skipClasses = Int(result.skipClasses)
        self.unitsPerClass = Int(result.unitsPerClass)
        self.deltaHundredths = result.deltaHundredths?.intValue
        self.deltaFormatted = result.deltaFormatted
        self.bufferRemainingUnits = result.bufferRemainingUnits
        self.recoveryNeededUnits = result.recoveryNeededUnits
        self.isPossibleToRecover = result.isPossibleToRecover
    }
}

/// Lightweight bridge delegating all attendance math to the pure-Kotlin `:shared` module.
///
/// SwiftUI views must never re-implement attendance formulas locally.
nonisolated enum SharedDomainBridge {
    /// Calculates attendance summary from exact unit counts via `AttendanceCalculator`.
    static func calculate(
        presentUnits: Int64,
        absentUnits: Int64,
        excusedUnits: Int64 = 0,
        cancelledUnits: Int64 = 0,
        targetPercent: Int = 75
    ) -> AttendanceSnapshot {
        let summary = AttendanceCalculator.shared.calculateFromCounts(
            presentUnits: presentUnits,
            absentUnits: absentUnits,
            excusedUnits: excusedUnits,
            cancelledUnits: cancelledUnits,
            targetPercent: Int32(targetPercent)
        )
        return AttendanceSnapshot(summary: summary)
    }

    /// Runs a read-only What-If simulation via `AttendanceSimulator`.
    static func simulate(
        presentUnits: Int64,
        absentUnits: Int64,
        excusedUnits: Int64 = 0,
        cancelledUnits: Int64 = 0,
        targetPercent: Int = 75,
        attendClasses: Int,
        skipClasses: Int,
        unitsPerClass: Int = 1
    ) -> SimulationSnapshot {
        let current = AttendanceCalculator.shared.calculateFromCounts(
            presentUnits: presentUnits,
            absentUnits: absentUnits,
            excusedUnits: excusedUnits,
            cancelledUnits: cancelledUnits,
            targetPercent: Int32(targetPercent)
        )
        let result = AttendanceSimulator.shared.simulate(
            current: current,
            attendClasses: Int32(attendClasses),
            skipClasses: Int32(skipClasses),
            unitsPerClass: Int32(unitsPerClass)
        )
        return SimulationSnapshot(result: result)
    }

    /// Formats a civil date label using `:shared`'s `EpochDayCalendar`.
    static func formattedTodayLabel(date: Date = .now) -> String {
        let epochDay = Int64(floor(date.timeIntervalSince1970 / 86_400))
        return EpochDayCalendar.shared.formatDayMonthYear(epochDay: epochDay)
    }

    /// Representative sample snapshot rendered on **Today** to verify the live Kotlin bridge.
    static func sampleTodaySnapshot() -> AttendanceSnapshot {
        // 24 present, 6 absent = 80.00% against a 75% target (can skip 2 classes)
        calculate(presentUnits: 24, absentUnits: 6, targetPercent: 75)
    }

    /// Representative recovery snapshot rendered in **Analytics** What-If preview.
    static func sampleAnalyticsSimulation(attendClasses: Int, skipClasses: Int) -> SimulationSnapshot {
        // 16 present, 8 absent = 66.66% against a 75% target (must attend 8 classes to recover)
        simulate(
            presentUnits: 16,
            absentUnits: 8,
            targetPercent: 75,
            attendClasses: attendClasses,
            skipClasses: skipClasses,
            unitsPerClass: 1
        )
    }
}
