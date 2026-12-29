import AppIntents
import notify
import os
import SwiftUI
import WidgetKit

@main
struct WeatherWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "weather", provider: Provider()) { EntryView(entry: $0) }
            .configurationDisplayName(weather.text(name: "app_name"))
            .supportedFamilies([.systemMedium, .systemLarge, .systemExtraLarge])
            .contentMarginsDisabled()
    }
}

struct Entry: TimelineEntry {
    let date: Date
    var start = Start()
}

struct Provider: TimelineProvider {
    /// Some hours ahead, should the app not be running to bring news.
    private static let hoursAhead = 6

    func placeholder(in context: Context) -> Entry { Entry(date: Date()) }

    func getSnapshot(in context: Context, completion: @escaping (Entry) -> Void) { completion(Entry(date: Date())) }

    func getTimeline(in context: Context, completion: @escaping (Timeline<Entry>) -> Void) {
        Logger(subsystem: "probe", category: "probe").notice("PROBE timeline \(context.isPreview) \(String(describing: context.family), privacy: .public)")
        let now = Date()
        var entries = [Entry(date: now, start: Turned.start(at: now))]
        for _ in 0..<Self.hoursAhead {
            let next = Calendar.current.nextDate(
                after: entries.last!.date, matching: DateComponents(minute: 0), matchingPolicy: .nextTime
            )!
            entries.append(Entry(date: next))
        }
        DispatchQueue.global().async {
            if weather.isRefreshOverdue { refresh() }
            completion(Timeline(entries: entries, policy: .atEnd))
        }
    }
}

private func refresh() {
    _ = weather.refreshWeather()
    weather.refreshWarnings()
}

/// What the arrows last led to. It is over soon, so that the widget begins with today again.
private enum Turned {
    private static let lasting: TimeInterval = 60

    static func start(at time: Date) -> Start {
        let saved = UserDefaults.standard.dictionary(forKey: "turned")
        guard let action = saved?["action"] as? String, let since = saved?["time"] as? Date,
            time.timeIntervalSince(since) < lasting
        else { return Start() }
        return Start(action: action) ?? Start()
    }

    static func save(_ action: String?) {
        UserDefaults.standard.set(action.map { ["action": $0, "time": Date()] as [String: Any] }, forKey: "turned")
    }
}

/// A click on an arrow, the place or the refresh button.
struct Click: AppIntent {
    static let title: LocalizedStringResource = "Weather"
    static let isDiscoverable = false

    @Parameter(title: "Action") var action: String

    init() {}

    init(action: String) { self.action = action }

    func perform() async throws -> some IntentResult {
        switch action {
        case "next_place": weather.showNextPlace()
        case "refresh": refresh()
        default: break
        }
        Turned.save(Start(action: action) == nil ? nil : action)
        // To the app, for the menu bar.
        notify_post("vu.linh.weather.changed")
        return .result()
    }
}

struct EntryView: View {
    let entry: Entry
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.displayScale) private var scale

    var body: some View {
        GeometryReader { space in
            PictureView(picture: picture(.content, space.size)) { area in
                if area.action == "settings" {
                    Link(destination: settings) { ClickableArea() }
                } else {
                    Button(intent: Click(action: area.action)) { ClickableArea() }.buttonStyle(.plain)
                }
            }
        }
        .widgetURL(settings)
        .containerBackground(for: .widget) {
            GeometryReader { space in
                PictureView(picture: picture(.background, space.size)) { _ in EmptyView() }
            }
        }
    }

    private var settings: URL { URL(string: "vu.linh.weather:settings")! }

    private func picture(_ part: Part, _ size: CGSize) -> Picture {
        weather.picture(
            at: entry.date, size: size, scale: scale, isNight: colorScheme == .dark, start: entry.start, part: part
        )
    }
}
