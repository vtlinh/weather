import SwiftUI

/// The Android app's settings, with the Mac's own controls.
struct SettingsView: View {
    @ObservedObject private var model = Model.shared
    @StateObject private var updates = Updates()
    @State private var showsReleases = false
    @AppStorage("showsInMenuBar") private var showsInMenuBar = true

    var body: some View {
        // Read again whenever anything changes, because one setting can hide another.
        let sections = weather.settings()
        let size = WidgetSurface.designSize
        VStack(spacing: 0) {
            WidgetPreview()
                .frame(width: size.width, height: size.height)
                .padding()
            Form {
                ForEach(sections, id: \.title) { section in
                    Section(section.title) {
                        ForEach(Array(section.rows.enumerated()), id: \.offset) { _, row in RowView(row: row) }
                    }
                }
                Section {
                    if model.hasWidget == true { Toggle("Show in menu bar", isOn: $showsInMenuBar) }
                    // The person can also change it in System Settings.
                    Toggle("Open at login", isOn: Binding(get: { SettingsFile.shared.opensAtLogin }, set: { openAtLogin($0) }))
                    LabeledContent(updates.installedText) {
                        if let action = updates.actionText {
                            Button(action, action: updates.install).disabled(updates.isInstalling)
                        }
                    }
                    Button(weather.text(name: "release_notes")) { showsReleases = true }.buttonStyle(.link)
                    Link(weather.text(name: "feature_request"), destination: updates.featureRequest)
                    Button("Quit") { NSApp.terminate(nil) }
                }
            }
            .formStyle(.grouped)
        }
        .sheet(isPresented: $showsReleases) { ReleaseNotes(releases: updates.releases) }
        .frame(minWidth: size.width + 40, idealWidth: size.width + 40, minHeight: 480, idealHeight: 720)
        .onAppear(perform: updates.check)
        // The window stays after it is closed, so it appears only once.
        .onReceive(NotificationCenter.default.publisher(for: NSWindow.didBecomeKeyNotification)) { _ in updates.check() }
    }

    private func openAtLogin(_ isOn: Bool) {
        do {
            try SettingsFile.shared.open(atLogin: isOn)
            model.changedByPerson()
        } catch {
            model.status = error.localizedDescription
        }
    }
}

private struct WidgetPreview: NSViewRepresentable {
    func makeNSView(context: Context) -> WidgetSurface { WidgetSurface() }

    func updateNSView(_ surface: WidgetSurface, context: Context) {}
}

private struct ReleaseNotes: View {
    let releases: [Release]
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 16) {
                Text(weather.text(name: "release_notes")).font(.headline)
                ForEach(releases, id: \.version) { release in
                    VStack(alignment: .leading, spacing: 4) {
                        Text(weather.text(name: release.isNew ? "new_version" : "version", value: release.version)).bold()
                        ForEach(release.notes, id: \.self) { Text("• " + $0) }
                    }
                }
            }
            .padding()
        }
        .frame(width: 400, height: 400)
        .toolbar {
            ToolbarItem(placement: .confirmationAction) { Button(weather.text(name: "close")) { dismiss() } }
        }
    }
}

private struct RowView: View {
    let row: SettingsRow
    @ObservedObject private var model = Model.shared

    var body: some View {
        switch row.control {
        case Control.onOff: Toggle(row.label, isOn: value.map({ $0 == 1 }, { $0 ? 1 : 0 }))
        case Control.choice:
            Picker(row.label, selection: value) {
                ForEach(Array(row.choices.enumerated()), id: \.offset) { index, choice in Text(choice).tag(index) }
            }
        case Control.slider:
            VStack(alignment: .leading) {
                Text(row.choices[Int(row.value)])
                Slider(value: value.map({ Double($0) }, { Int($0) }), in: 0...Double(row.choices.count - 1), step: 1)
                    .labelsHidden()
            }
        case Control.color:
            ColorPicker(row.label, selection: value.map(Color.init(argb:), \.argb), supportsOpacity: false)
        case Control.followLocation:
            Toggle(
                row.label,
                isOn: Binding(
                    get: { weather.followsLocation },
                    set: {
                        $0 ? weather.followLocation() : weather.stopFollowingLocation()
                        model.changedByPerson()
                    }
                )
            )
        case Control.searchPlace:
            PlaceSearch(label: row.label) {
                weather.pickPlace(city: $0)
                model.changedByPerson()
            }
        case Control.favorites: FavoritesView(addText: row.label)
        default:
            LabeledContent(model.status ?? "") {
                Button(row.label) { model.refresh(isAsked: true) }.disabled(model.isRefreshing || !weather.hasPlace)
            }
        }
    }

    private var value: Binding<Int> {
        Binding(
            get: { Int(row.value) },
            set: {
                row.value = Int32(truncatingIfNeeded: $0)
                model.changedByPerson()
            }
        )
    }
}

extension Binding {
    fileprivate func map<T>(_ read: @escaping (Value) -> T, _ write: @escaping (T) -> Value) -> Binding<T> {
        Binding<T>(get: { read(wrappedValue) }, set: { wrappedValue = write($0) })
    }
}

extension Color {
    fileprivate init(argb: Int) {
        func part(_ shift: Int) -> Double { Double((argb >> shift) & 0xFF) / 255 }
        self.init(.sRGB, red: part(16), green: part(8), blue: part(0))
    }

    fileprivate var argb: Int {
        let color = NSColor(self).usingColorSpace(.sRGB) ?? .white
        func part(_ share: CGFloat, _ shift: Int) -> Int { Int((share * 255).rounded()) << shift }
        return 0xFF << 24 | part(color.redComponent, 16) | part(color.greenComponent, 8) | part(color.blueComponent, 0)
    }
}

/// Finds a city or address, and lets the person choose from what it finds.
private struct PlaceSearch: View {
    let label: String
    var text = ""
    let onChosen: (City) -> Void
    @State private var typed = ""
    @State private var found: [City] = []
    @State private var problem: String?

    var body: some View {
        TextField(label, text: $typed, prompt: Text(text)).onSubmit(search)
        if let problem { Text(problem).foregroundStyle(.secondary) }
        ForEach(Array(found.enumerated()), id: \.offset) { _, city in
            Button(city.fullName) {
                found = []
                typed = ""
                onChosen(city)
            }
            .buttonStyle(.link)
        }
    }

    private func search() {
        let asked = typed.trimmingCharacters(in: .whitespaces)
        guard !asked.isEmpty else { return }
        problem = weather.text(name: "searching")
        found = []
        Model.shared.search(asked) { cities in
            found = cities ?? []
            problem = cities == nil ? weather.text(name: "search_failed")
                : found.isEmpty ? weather.text(name: "nothing_found") : nil
        }
    }
}

private struct FavoritesView: View {
    let addText: String
    @State private var form: OpenForm?

    /// With no favorite, for a new one.
    private struct OpenForm: Identifiable {
        let id = UUID()
        let favorite: Favorite?
    }

    var body: some View {
        ForEach(weather.favorites, id: \.id) { favorite in
            LabeledContent {
                Button(weather.text(name: "edit")) { form = OpenForm(favorite: favorite) }
            } label: {
                Text(favorite.name)
                Text(favorite.city.fullName)
            }
        }
        Button(addText) { form = OpenForm(favorite: nil) }
            .sheet(item: $form) { FavoriteForm(favorite: $0.favorite) }
    }
}

private struct FavoriteForm: View {
    let favorite: Favorite?
    @State private var name: String
    @State private var city: City?
    @Environment(\.dismiss) private var dismiss

    init(favorite: Favorite?) {
        self.favorite = favorite
        _name = State(initialValue: favorite?.label ?? "")
        _city = State(initialValue: favorite?.city)
    }

    var body: some View {
        Form {
            TextField(weather.text(name: "favorite_label"), text: $name)
            PlaceSearch(label: weather.text(name: "search_place"), text: city?.fullName ?? "") { city = $0 }
        }
        .formStyle(.grouped)
        .frame(width: 400, height: 260)
        .toolbar {
            if let favorite {
                ToolbarItem(placement: .destructiveAction) {
                    Button(weather.text(name: "remove")) { close { weather.removeFavorite(favorite: favorite) } }
                }
            }
            ToolbarItem(placement: .cancellationAction) {
                Button(weather.text(name: "cancel")) { dismiss() }
            }
            ToolbarItem(placement: .confirmationAction) {
                Button(weather.text(name: "save")) {
                    guard let city else { return }
                    close {
                        weather.saveFavorite(
                            favorite: favorite, name: name.trimmingCharacters(in: .whitespaces), city: city
                        )
                    }
                }
                .disabled(city == nil)
            }
        }
    }

    private func close(_ change: () -> Void) {
        change()
        Model.shared.changedByPerson()
        dismiss()
    }
}
