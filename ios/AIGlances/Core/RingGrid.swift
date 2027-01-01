import Foundation

/// How the ring style divides a widget. The same rules as on Android, which also has smaller ones
/// for a provider that would be left out.
struct RingGrid: Equatable, Sendable {
    /// Below this the rings and the logo run together.
    static let minDiameter = 40.0
    static let maxDiameter = 96.0
    /// Labels only come with rings that stay at least this large beside them.
    static let minLabeled = 48.0
    private static let minGap = 8.0
    /// Another row has to make the rings this much larger. Otherwise they stay side by side.
    private static let worthARow = 1.2

    var columns: Int
    var rows: Int
    /// Of every outer ring: neighbors are equally large, whatever they show.
    var diameter: Double
    var hasLabels: Bool

    var capacity: Int { columns * rows }

    /// The largest rings that show all `count` providers, or as many of the smallest as fit. `labelHeight` is what a line of
    /// text below a ring takes.
    static func fitting(_ count: Int, width: Double, height: Double, labelHeight: Double) -> RingGrid {
        let labeled = largest(count, width, height, label: labelHeight)
        if labeled.diameter >= minLabeled { return labeled }
        let plain = largest(count, width, height, label: 0)
        if plain.diameter >= minDiameter { return plain }
        func fits(_ space: Double) -> Int { max(1, Int(space / (minDiameter + minGap))) }
        let (columns, rows) = (fits(width), fits(height))
        return RingGrid(columns: columns, rows: rows, diameter: diameter(width / Double(columns), height / Double(rows)), hasLabels: false)
    }

    private static func largest(_ count: Int, _ width: Double, _ height: Double, label: Double) -> RingGrid {
        let all = (1...max(count, 1)).map { rows in
            let columns = max(1, (count + rows - 1) / rows)
            return RingGrid(
                columns: columns, rows: rows, diameter: diameter(width / Double(columns), height / Double(rows) - label), hasLabels: label > 0
            )
        }
        return all.dropFirst().reduce(all[0]) { $1.diameter > $0.diameter * worthARow ? $1 : $0 }
    }

    private static func diameter(_ width: Double, _ height: Double) -> Double {
        let space = min(width, height)
        return min(max((min(space - minGap, space / 1.12) / 2).rounded(.down) * 2, 24), maxDiameter)
    }
}

/// The part of a ring that `percent` takes, from 0 to 1, with its round ends. `thickness` is the line's width as a share of
/// its circle's diameter. Something used is at least a dot, and something left at least a gap.
func ringShare(_ percent: Double, thickness: Double) -> Double {
    if percent <= 0 { return 0 }
    if percent >= 100 { return 1 }
    let dot = thickness / .pi
    return min(max(percent / 100, dot), 1 - 0.6 * dot)
}
