import AlarmKit
import SwiftUI

struct GroupReview: Identifiable {
  let id = UUID()
  let title, detail: String
  let command: GroupCommand
  var rule: FrozenRule?
  var danger = false
}

struct ConfirmGroup: View {
  @Environment(GroupSync.self) var sync
  @Environment(\.dismiss) var dismiss
  let review: GroupReview
  var success: () -> Void = {}
  @State private var saving = false
  var body: some View {
    NavigationStack {
      Shelf {
        Tile {
          Image(systemName: review.danger ? "exclamationmark.circle" : "person.2.badge.gearshape")
            .font(.title).foregroundStyle(review.danger ? Color.red : Color.bridge)
          Text(review.title).font(.title2.bold())
          Text(review.detail).fixedSize(horizontal: false, vertical: true)
          Text(
            t(
              "After confirmation, each connected phone updates on its next sync.",
              "Tras confirmar, cada teléfono se actualiza al sincronizar.")
          )
          .foregroundStyle(.secondary).font(.subheadline)
        }
      }.safeAreaInset(edge: .bottom) {
        VStack(spacing: 4) {
          Button {
            saving = true
            Task {
              let ok = await sync.change(review.command, rule: review.rule)
              saving = false
              dismiss()
              if ok { success() }
            }
          } label: {
            if saving { ProgressView() } else { Text(t("Confirm", "Confirmar")) }
          }.buttonStyle(Primary()).disabled(saving || sync.busy).accessibilityIdentifier(
            "confirmChange")
          Button(t("Cancel", "Cancelar"), role: .cancel) { dismiss() }.frame(
            maxWidth: .infinity, minHeight: 46
          )
          .disabled(saving).accessibilityIdentifier("cancelChange")
        }.padding(.horizontal, 20).padding(.top, 12).background(Color.canvas)
      }.navigationTitle(t("Review change", "Revisar cambio")).navigationBarTitleDisplayMode(.inline)
    }.presentationDetents([.fraction(0.75), .large]).interactiveDismissDisabled(saving)
  }
}

struct SharingStatus: View {
  @Environment(GroupSync.self) var sync
  @Environment(Bridge.self) var bridge
  var body: some View {
    if sync.offline || sync.departures > 0 || sync.resolutions > 0 {
      Tile {
        Label(t("Sync pending", "Sincronización pendiente"), systemImage: "wifi.exclamationmark")
          .font(.headline)
        if sync.departures > 0 {
          Text(
            t(
              "Left on this iPhone. The other phone may still ring until you reconnect.",
              "Ya saliste en este iPhone. El otro puede sonar hasta que te reconectes."))
        } else if sync.resolutions > 0 {
          Text(
            t(
              "Your check-in result is saved here. Reconnect to share it.",
              "El resultado está guardado aquí. Vuelve a conectarte para compartirlo."))
        } else {
          Text(SharingIssue("offline").localizedDescription)
        }
        Button(t("Try again", "Reintentar")) { Task { await sync.refresh() } }
      }
    }
    if let problem = sync.problem {
      Tile {
        Text(problem).foregroundStyle(.primary)
        Button(t("Dismiss", "Cerrar")) {
          sync.problem = nil
          Task { await sync.refresh() }
        }
      }
    }
    if !bridge.authorized && sync.view != nil {
      Tile {
        Label(
          t("Allow alarms on this iPhone", "Activa las alarmas en este iPhone"),
          systemImage: "alarm"
        ).font(.headline)
        if PhoneClock.status == .notDetermined {
          Button(t("Allow alarms", "Permitir alarmas")) {
            Task {
              do {
                try await PhoneClock.allow()
                bridge.refresh()
                await sync.refresh()
              } catch { bridge.fail(error) }
            }
          }
        } else {
          SettingsLinkButton()
        }
      }
    }
  }
}

struct GroupsHome: View {
  @Environment(GroupSync.self) var sync
  @State private var account = false
  @State private var inviting = false
  @State private var path = [String]()
  var body: some View {
    NavigationStack(path: $path) {
      Shelf {
        if let model = sync.view {
          HStack {
            Text("@" + model.name).font(.headline)
            Spacer()
            if let last = sync.last {
              Text(t("Synced ", "Última vez ") + last.shortTime).font(.footnote).foregroundStyle(
                .secondary)
            }
          }.padding(.horizontal, 4)
          SharingStatus()
          Button {
            inviting = true
          } label: {
            Label(t("New group", "Nuevo grupo"), systemImage: "person.badge.plus")
          }
          .buttonStyle(Primary()).accessibilityIdentifier("invite")
          ForEach(model.groups) { pair in
            NavigationLink(value: pair.id) {
              Tile {
                HStack {
                  Badge(
                    style: Style(name: pair.name, tint: pair.joined ? 0 : 1, symbol: "person.2"))
                  VStack(alignment: .leading) {
                    Text(pair.name).font(.headline)
                    Text(pair.people).font(.subheadline).foregroundStyle(.secondary)
                  }
                  Spacer(minLength: 0)
                  Image(systemName: "chevron.right").foregroundStyle(.secondary)
                }
                if !pair.joined {
                  Text(
                    pair.guest == model.name
                      ? t("Review invitation", "Revisar invitación")
                      : t("Invitation sent", "Invitación enviada")
                  )
                  .foregroundStyle(Color.bridge).font(.subheadline.bold())
                } else if let next = pair.events.first(where: { $0.at > Date.now.millis }) {
                  Text(next.label + " · " + next.next(Date.now.millis).date.withDay)
                  StatusTag(pair: pair, item: next)
                } else {
                  Text(t("No upcoming alarms", "Sin alarmas próximas")).foregroundStyle(.secondary)
                }
              }
            }.buttonStyle(.plain).accessibilityIdentifier("pair-" + pair.name)
          }
          if model.groups.isEmpty {
            Tile {
              Label(t("Wake up together", "Despierten juntos"), systemImage: "person.2").font(
                .title3.bold())
              Text(
                t(
                  "Invite a friend by username or give them yours. Accept once and every group alarm goes to both phones. Each of you can stop or snooze your own alarm.",
                  "Invita por nombre de usuario o comparte el tuyo. Acepta una vez y cada alarma del grupo irá a ambos teléfonos. Cada uno puede parar o posponer la suya."
                ))
            }
          }
          Tile {
            Text(
              t(
                "Open Bridge on both phones after a change. This iPhone checks for updates while Bridge is open. Saved alarms run in iOS.",
                "Abre Bridge en ambos teléfonos después de un cambio. Este iPhone se actualiza mientras Bridge está abierta. iOS controla las alarmas guardadas."
              )
            ).font(.subheadline)
            if !sync.notifications {
              Button(t("Enable group notifications", "Activar notificaciones")) {
                Task { await sync.alerts() }
              }.accessibilityIdentifier("notify")
              SettingsLinkButton().font(.subheadline)
            }
          }
        } else {
          PilotLogin()
        }
      }.navigationTitle(t("Groups", "Grupos"))
        .toolbar {
          if sync.view != nil {
            Button(t("Sync now", "Actualizar"), systemImage: "arrow.clockwise") {
              Task { await sync.refresh() }
            }.disabled(sync.updating)
            Button(t("Account", "Cuenta"), systemImage: "person.crop.circle") { account = true }
              .accessibilityIdentifier("account")
          }
        }.navigationDestination(for: String.self) { id in
          if let model = sync.view, let pair = model.groups.first(where: { $0.id == id }) {
            PairView(pair: pair, me: model.name)
          } else {
            ContentUnavailableView(t("Group ended", "Grupo cerrado"), systemImage: "person.2.slash")
          }
        }
        .sheet(isPresented: $inviting) {
          if let model = sync.view { PermissionEditor(me: model.name, pair: nil) }
        }
        .sheet(isPresented: $account) { if let model = sync.view { PilotAccount(model: model) } }
        .onChange(of: sync.view?.uid) {
          path = []
          account = false
          inviting = false
        }
        .onChange(of: sync.routed) { path = [] }
    }
  }
}

struct PilotLogin: View {
  @Environment(GroupSync.self) var sync
  @State private var create = true
  @State private var name = ""
  @State private var password = ""
  @State private var address = GroupHTTP.initialAddress
  @State private var review = false

  private var confirmationMessage: String {
    let notice = create
      ? t(
        "Calendar access is a separate choice.",
        "El acceso al calendario se elige por separado.")
      : t(
        "This replaces the previous phone for this account. An offline phone may still ring.",
        "Se sustituirá el teléfono anterior. Sin conexión aún puede sonar.")
    return "@\(name.clean) · \(address.clean)\n\(notice)"
  }

  var body: some View {
    Tile {
      Label(t("Alarms for two", "Alarmas para dos"), systemImage: "person.2").font(.title2.bold())
      Text(
        t(
          "Join once. Both phones receive every alarm in the group. Personal alarms work without an account.",
          "Acepta una vez. Ambos teléfonos reciben las alarmas del grupo. Las personales funcionan sin cuenta."
        ))
    }
    Tile {
      Picker(t("Account", "Cuenta"), selection: $create) {
        Text(t("Create account", "Crear cuenta")).tag(true)
        Text(t("Sign in", "Entrar")).tag(false)
      }.pickerStyle(.segmented)
      TextField(t("Username", "Usuario"), text: $name).textContentType(.username)
        .textInputAutocapitalization(.never)
        .autocorrectionDisabled().accessibilityIdentifier("username")
      SecureField(t("Password", "Contraseña"), text: $password)
        .accessibilityIdentifier("password")
      Text(
        t(
          "3–24 letters, numbers or underscores. Start with a letter. Use a test password of 12–128 characters.",
          "Usa de 3 a 24 letras, números o guiones bajos. Empieza por letra. Elige una contraseña de prueba de 12–128 caracteres."
        )
      )
      .font(.footnote).foregroundStyle(.secondary)
      TextField(t("Trusted server", "Servidor de confianza"), text: $address).keyboardType(.URL)
        .textInputAutocapitalization(.never)
        .autocorrectionDisabled().accessibilityIdentifier("server")
      Text(
        t(
          "Use a server you trust. Its operator can read shared information. Personal appointments and answers stay here.",
          "Usa un servidor de confianza. Quien lo administra puede leer la información compartida. Tus citas y respuestas se quedan aquí."
        )
      ).font(.footnote)
      Button(create ? t("Create account", "Crear cuenta") : t("Sign in", "Entrar")) {
        review = true
      }
      .buttonStyle(Primary()).disabled(
        sync.busy || name.clean.isEmpty || password.clean.utf16.count < 12 || address.clean.isEmpty
      )
      .accessibilityIdentifier("enter")
      if sync.busy { ProgressView() }
      if let issue = sync.problem { Text(issue).font(.subheadline).foregroundStyle(.red) }
    }.textFieldStyle(.roundedBorder)
      .alert(
        create
          ? t("Create a test account?", "¿Crear una cuenta de prueba?")
          : t("Sign in on this iPhone?", "¿Entrar en este iPhone?"), isPresented: $review
      ) {
        Button(t("Confirm", "Confirmar")) {
          let secret = password
          password = ""
          Task { await sync.signIn(address: address, user: name, password: secret, create: create) }
        }
        Button(t("Cancel", "Cancelar"), role: .cancel) {}
      } message: {
        Text(confirmationMessage)
      }
  }
}

struct PilotAccount: View {
  @Environment(GroupSync.self) var sync
  @Environment(\.dismiss) var dismiss
  let model: GroupSnapshot
  @State private var review: GroupReview?
  @State private var exit = false
  @State private var erase = false
  var body: some View {
    NavigationStack {
      Form {
        Section("@" + model.name) {
          Text(sync.address)
          Button(
            model.muted
              ? t("Allow invitations", "Aceptar invitaciones")
              : t("Pause invitations", "Pausar invitaciones")
          ) {
            var action = GroupCommand.change("invitations")
            action.muted = !model.muted
            review = GroupReview(
              title: model.muted
                ? t("Allow invitations?", "¿Aceptar invitaciones?")
                : t("Pause invitations?", "¿Pausar invitaciones?"),
              detail: t(
                "Current memberships and existing invitations stay the same.",
                "Tus grupos e invitaciones actuales no cambian."), command: action)
          }
        }
        Section {
          Button(t("Sign out", "Cerrar sesión")) {
            erase = false
            exit = true
          }
          Button(t("Delete account", "Eliminar cuenta"), role: .destructive) {
            erase = true
            exit = true
          }
        } footer: {
          Text(
            t(
              "To delete your account, sign in again within the last ten minutes. Group schedules are separate from personal alarms.",
              "Para borrar tu cuenta inicia sesión en los últimos diez minutos. Las alarmas personales se conservan."
            ))
        }
        if let issue = sync.problem { Text(issue) }
      }.navigationTitle(t("Account", "Cuenta")).navigationBarTitleDisplayMode(.inline)
        .toolbar { Button(t("Done", "Listo")) { dismiss() } }
        .sheet(item: $review) { item in ConfirmGroup(review: item) { dismiss() } }
        .alert(
          erase ? t("Delete account?", "¿Eliminar cuenta?") : t("Sign out?", "¿Cerrar sesión?"),
          isPresented: $exit
        ) {
          Button(t("Confirm", "Confirmar"), role: .destructive) {
            Task { await sync.signOut(delete: erase) }
          }
          Button(t("Cancel", "Cancelar"), role: .cancel) {}
        } message: {
          Text(
            erase
              ? t(
                "Permanently remove your account and end every group for both members. Offline phones update when they reconnect.",
                "Se borrará la cuenta y terminarán todos los grupos para los dos. Los teléfonos sin conexión se actualizarán al volver."
              )
              : t(
                "This removes shared alarms from this iPhone. The group stays active. Unsent changes and results will be lost.",
                "Este iPhone perderá las alarmas compartidas. El grupo seguirá activo. Se perderán los cambios y resultados sin enviar."
              ))
        }
    }
  }
}
