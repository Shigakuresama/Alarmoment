import SwiftUI

struct GroupCalendars: View {
  @Environment(Bridge.self) var bridge
  @Environment(GroupSync.self) var sync
  let pair: Pair
  let me: String
  @State private var sharing = false
  @State private var review: GroupReview?
  var body: some View {
    if !pair.feeds.isEmpty || pair.can(me, .calendar) {
      Tile {
        Label(t("Shared calendars", "Calendarios compartidos"), systemImage: "calendar")
          .font(.headline)
        ForEach(pair.feeds) { feed in feedInfo(feed) }
        if pair.can(me, .calendar) {
          if bridge.book.sources.isEmpty {
            Text(
              t(
                "Set up your rules in Calendars first.",
                "Primero configura tus reglas en Calendarios.")
            ).font(.subheadline)
          } else {
            Button(
              pair.feeds.contains(where: { $0.by == me })
                ? t("Review calendar rules", "Revisar reglas")
                : t("Share a calendar", "Compartir calendario")
            ) {
              sharing = true
            }.accessibilityIdentifier("share")
          }
        }
      }.sheet(isPresented: $sharing) { CalendarSharing(pair: pair, me: me) }
        .sheet(item: $review) { item in ConfirmGroup(review: item) }
    }
  }
  @ViewBuilder func feedInfo(_ feed: GroupFeed) -> some View {
    let rule = sync.grants.first(where: { $0.token == feed.rule })
    let source = bridge.book.sources.first(where: { $0.id == rule?.calendar.id })
    let times = pair.events.filter { $0.feed == feed.id && $0.at > Date.now.millis }
    Divider()
    Text((source?.style.name ?? t("Calendar reminder", "Aviso de calendario")) + " · @" + feed.by)
      .bold()
    Text(t("Last calendar check · ", "Última revisión · ") + feed.checked.date.withDay)
      .foregroundStyle(.secondary).font(.footnote)
    if sync.paused.contains(feed.id) {
      Text(
        t(
          "Updates paused. Check access, the source and the 60-match limit. Earlier alarms may still ring.",
          "En pausa. Revisa permisos, origen y límite de 60 eventos. Las alarmas anteriores pueden sonar."
        ))
    }
    if let old = rule?.calendar, let source,
      old.all != source.all || old.prefix != source.prefix || old.lead != source.lead
    {
      Text(
        t(
          "Personal rules changed. The group keeps the approved rule until you confirm a change.",
          "Tus reglas personales cambiaron. El grupo conserva la regla aprobada hasta que confirmes el cambio."
        ))
    }
    if let rule {
      Text(rule.calendar.detail + " · \(rule.calendar.lead) min").font(.subheadline)
    }
    if times.isEmpty {
      Text(t("No matches ahead", "Sin coincidencias futuras"))
    } else {
      ForEach(Array(times.prefix(1))) { item in
        Text(item.next(Date.now.millis).date.withDay).font(.title3.bold())
        DeliveryInfo(pair: pair, item: item)
      }
      if times.count > 1 {
        DisclosureGroup(t("All times", "Todos los horarios")) {
          ForEach(times) { item in
            VStack(alignment: .leading, spacing: 5) {
              Text(item.next(Date.now.millis).date.withDay)
              DeliveryInfo(pair: pair, item: item)
            }.padding(.vertical, 8)
          }
        }
      }
    }
    if feed.by == me || pair.owner == me {
      Button(t("Disconnect calendar", "Desconectar calendario"), role: .destructive) {
        var command = GroupCommand.change("disconnect", pair)
        command.feed = feed.id
        let description = t(
          "Remove \(times.count) shared times. Personal alarms and calendar events stay.",
          "Se quitarán \(times.count) horarios compartidos. Se conservarán las alarmas personales y las citas."
        )
        review = GroupReview(
          title: t("Disconnect for both?", "¿Desconectar para ambos?"),
          detail: pair.name + " · " + pair.people + "\n" + description, command: command,
          danger: true)
      }.accessibilityIdentifier("disconnect")
    }
  }
}

struct CalendarSharing: View {
  @Environment(Bridge.self) var bridge
  @Environment(GroupSync.self) var sync
  @Environment(\.dismiss) var dismiss
  let pair: Pair
  let me: String
  @State private var review: GroupReview?
  @State private var problem: String?
  var body: some View {
    NavigationStack {
      Shelf {
        Text(
          t(
            "Only matching times and opaque identifiers are shared. Choose one phone for each calendar to avoid duplicate rings.",
            "Solo se comparten las horas coincidentes e identificadores privados. Comparte cada calendario desde un solo teléfono para evitar duplicados."
          )
        ).font(.subheadline)
        ForEach(bridge.book.sources) { source in
          let existing = pair.feeds.first(where: {
            $0.source == fingerprint("source", pair.id, source.id)
          })
          Tile {
            HStack {
              Badge(style: source.style)
              Text(source.style.name).font(.headline)
            }
            Text(source.detail + " · \(source.lead) min")
            if existing == nil || existing?.by == me {
              Button(
                existing == nil
                  ? t("Preview times", "Revisar horarios")
                  : t("Preview new rule", "Revisar regla nueva")
              ) {
                prepare(source, feed: existing)
              }.buttonStyle(Primary()).accessibilityIdentifier("preview-" + source.style.name)
            } else {
              Text(t("Already connected by your partner.", "Ya lo comparte tu compañero."))
            }
          }
        }
        if let issue = problem ?? sync.problem { Text(issue) }
      }.navigationTitle(t("Share calendar", "Compartir calendario")).navigationBarTitleDisplayMode(
        .inline
      )
      .toolbar { Button(t("Cancel", "Cancelar")) { dismiss() } }
      .sheet(item: $review) { value in ConfirmGroup(review: value) { dismiss() } }
    }
  }
  func prepare(_ source: SourceRule, feed: GroupFeed?) {
    problem = nil
    do {
      let rule = FrozenRule(source, group: pair.id, feed: feed?.id)
      let values = try rule.entries(bridge.appointments(source.id), now: .now)
      let times = values.prefix(6).map { entry in
        Match.fire(entry.at.date, lead: source.lead, now: .now)?.withDay ?? "–"
      }.joined(separator: "\n")
      var detail =
        "\(pair.name) · \(pair.people)\n\n\(source.style.name) · \(source.detail) · \(source.lead) min\n"
      detail += t("Matching alarms · \(values.count)", "Coincidencias · \(values.count)")
      detail += "\n" + times + "\n\n"
      detail += t(
        "Include future matches. Your partner sees “Calendar reminder”. Events already scheduled by this phone use their personal alarm.",
        "Incluye futuras coincidencias. La otra persona verá «Aviso de calendario». Las citas ya programadas usan su alarma personal."
      )
      let other = Set(pair.events.filter { $0.feed != nil && $0.feed != feed?.id }.map(\.at))
      if values.contains(where: { other.contains($0.at) }) {
        detail +=
          "\n\n"
          + t(
            "Another shared calendar has matching times. Cancel if they are the same events to avoid two alarms.",
            "Hay horarios iguales en otro calendario compartido. Si son las mismas citas, cancela para evitar alarmas duplicadas."
          )
      }
      if let feed {
        let old = Set(
          pair.events.filter { $0.feed == feed.id && $0.at > Date.now.millis }.map {
            SharedEntry(key: String($0.id.dropFirst(feed.id.count + 1)), at: $0.at)
          })
        let new = Set(values)
        detail +=
          "\n"
          + t(
            "Add \(new.subtracting(old).count) · Remove \(old.subtracting(new).count)",
            "Añadir \(new.subtracting(old).count) · Quitar \(old.subtracting(new).count)")
      }
      review = GroupReview(
        title: feed == nil
          ? t("Share these times?", "¿Compartir estos horarios?")
          : t("Replace the shared rule?", "¿Cambiar la regla compartida?"),
        detail: detail, command: rule.command(pair, values), rule: rule)
    } catch { problem = error.localizedDescription }
  }
}
