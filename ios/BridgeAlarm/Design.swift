import SwiftUI

extension Color {
  static let sea = Color(red: 0.043, green: 0.212, blue: 0.231)
  static let foam = Color(red: 0.74, green: 0.96, blue: 0.84)
  static let apricot = Color(red: 1.0, green: 0.72, blue: 0.49)
  static var bridge: Color {
    Color(
      uiColor: UIColor { traits in
        traits.userInterfaceStyle == .dark
          ? UIColor(red: 0.54, green: 0.89, blue: 0.77, alpha: 1)
          : UIColor(red: 0.01, green: 0.37, blue: 0.33, alpha: 1)
      })
  }
  static let canvas = Color(
    uiColor: UIColor { traits in
      traits.userInterfaceStyle == .dark
        ? UIColor(red: 0.026, green: 0.089, blue: 0.101, alpha: 1)
        : UIColor(red: 0.953, green: 0.973, blue: 0.96, alpha: 1)
    })
  static let card = Color(
    uiColor: UIColor { traits in
      traits.userInterfaceStyle == .dark
        ? UIColor(red: 0.064, green: 0.151, blue: 0.164, alpha: 1) : .white
    })
}

extension Date {
  var shortTime: String { formatted(date: .omitted, time: .shortened) }
  var dayText: String {
    if Calendar.current.isDateInToday(self) { return t("Today", "Hoy") }
    if Calendar.current.isDateInTomorrow(self) { return t("Tomorrow", "Mañana") }
    return formatted(.dateTime.weekday().month().day())
  }
  var withDay: String { dayText + " · " + shortTime }
}

extension Style {
  static var palette: [(String, Color)] {
    [
      (t("Mint", "Menta"), .foam),
      (t("Peach", "Durazno"), .apricot),
      (t("Sky", "Cielo"), Color(red: 0.68, green: 0.85, blue: 1)),
      (t("Lilac", "Lila"), Color(red: 0.84, green: 0.79, blue: 1)),
      (t("Rose", "Rosa"), Color(red: 1, green: 0.77, blue: 0.83)),
      (t("Sun", "Sol"), Color(red: 1, green: 0.88, blue: 0.56)),
    ]
  }
  var color: Color { Self.palette.indices.contains(tint) ? Self.palette[tint].1 : .foam }
  static var names: [String] {
    [
      t("Work", "Trabajo"), t("Sun", "Sol"), t("Home", "Casa"), t("Heart", "Corazón"),
      t("Travel", "Viajes"), t("Book", "Libro"), t("Leaf", "Hoja"), t("Music", "Música"),
      t("Family", "Familia"), t("Exercise", "Ejercicio"), t("Alarm", "Alarma"),
      t("Calendar", "Calendario"),
    ]
  }
}

struct Badge: View {
  var style: Style
  var body: some View {
    Image(systemName: style.symbol).font(.title3.weight(.medium)).foregroundStyle(Color.sea)
      .frame(width: 46, height: 46).background(style.color, in: .circle).accessibilityHidden(true)
  }
}

struct Tile<Content: View>: View {
  @ViewBuilder let content: () -> Content
  var body: some View {
    VStack(alignment: .leading, spacing: 12, content: content)
      .padding(18).frame(maxWidth: .infinity, alignment: .leading)
      .background(Color.card, in: RoundedRectangle(cornerRadius: 24))
  }
}

struct Shelf<Content: View>: View {
  @ViewBuilder let content: () -> Content
  var body: some View {
    ScrollView {
      LazyVStack(alignment: .leading, spacing: 14, content: content)
        .padding(.horizontal, 18).padding(.bottom, 32).padding(.top, 6)
    }.background(Color.canvas).scrollDismissesKeyboard(.interactively)
  }
}

struct Primary: ButtonStyle {
  func makeBody(configuration: Configuration) -> some View {
    configuration.label.font(.headline).frame(maxWidth: .infinity, minHeight: 48)
      .foregroundStyle(Color.sea).background(Color.foam, in: Capsule())
      .opacity(configuration.isPressed ? 0.65 : 1.0)
  }
}

struct Sunrise: View {
  let next: Wake?
  @Environment(\.accessibilityReduceMotion) var reduced
  @ScaledMetric(relativeTo: .largeTitle) var size = 58.0
  var body: some View {
    VStack(alignment: .leading, spacing: 5) {
      Label(
        next?.snoozeTime == nil ? t("Up next", "Próxima alarma") : t("Snoozed", "Pospuesta"),
        systemImage: next?.snoozeTime == nil ? "sun.horizon" : "zzz"
      )
      .font(.subheadline.weight(.semibold)).foregroundStyle(Color.foam)
      if let next {
        Text(next.next.shortTime).font(
          .system(size: min(86, size), weight: .semibold, design: .rounded)
        )
        .monospacedDigit().lineLimit(1).minimumScaleFactor(0.47)
        .contentTransition(reduced ? .identity : .numericText())
        Text(next.next.dayText + " · " + next.name).font(.body.weight(.medium)).lineLimit(2)
      } else {
        Text(t("No alarms set", "Sin alarmas")).font(.largeTitle.bold()).padding(.top, 6)
        Text(t("Choose a time to get started.", "Elige una hora para empezar.")).font(.body)
      }
      Color.clear.frame(height: 125)
    }.frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 22).padding(.top, 22)
      .foregroundStyle(Color.white)
      .background(alignment: .bottom) {
        ZStack(alignment: .bottom) {
          Color.sea
          Image("Horizon").resizable().scaledToFill()
            .frame(height: 134, alignment: .bottom)
            .clipped()
            .mask(
              LinearGradient(
                colors: [.clear, .black, .black], startPoint: .top,
                endPoint: UnitPoint(x: 0.5, y: 0.56))
            ).accessibilityHidden(true)
        }
      }
      .clipShape(RoundedRectangle(cornerRadius: 29))
      .accessibilityElement(children: .combine)
  }
}
