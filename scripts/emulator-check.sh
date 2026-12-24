#!/usr/bin/env bash
# Launch a new device in an isolated directory. Never run against a connected phone.
#
#   emulator-check.sh                  every segment below on one emulated-camera device
#   emulator-check.sh --challenges     the QR fixture and live challenges on a QR-camera device
#   emulator-check.sh --qr-only        only the QR fixture
#   emulator-check.sh --shard N        one CI shard, on one fresh device
#   emulator-check.sh --segments "a b" chosen segments, in the order of the list below
set -euo pipefail
cd "$(dirname "$0")/.."
# shellcheck source=scripts/env.sh
source scripts/env.sh
app=app.bridgealarm.dev

# Segments of the emulated-camera run, in their original order. Each one sets up the app and device
# state its tests rely on, so a shard can start with any of them on a fresh emulator.
order=(setup journeys_a journeys_b display studio_a1 studio_a2 studio_b1a studio_b1b studio_b2 group_reminder category_fold spanish_welcome bubble_overlay)
# The CI matrix runs one shard per job. "challenges" needs the QR camera, so it gets its own device.
# scripts/check-emulator-shards.py fails unless every segment is in exactly one shard, in order, and
# every run_cases line belongs to a segment. Keep each shard near 10-15 minutes of test time.
shards=(
  ""
  "setup"
  "journeys_a"
  "journeys_b"
  "display"
  "studio_a1"
  "studio_a2"
  "studio_b1a"
  "studio_b1b"
  "studio_b2"
  "group_reminder category_fold spanish_welcome bubble_overlay"
  "challenges"
)

usage() {
  echo 'Usage: emulator-check.sh [--qr-only|--challenges|--shard N|--segments "name ..."]' >&2
  exit 2
}
# This fixture contains only https://example.invalid/alarmoment-test. Treat the QR as data.
qr_camera="imagefile:$PWD/scripts/testdata/qr-camera.png"
case "${1:-}" in
  "") camera=emulated; run=("${order[@]}") ;;
  --qr-only) (( $# == 1 )) || usage; camera=$qr_camera; run=(qr) ;;
  --challenges) (( $# == 1 )) || usage; camera=$qr_camera; run=(qr live) ;;
  --segments)
    (( $# == 2 )) || usage
    camera=emulated
    read -r -a run <<<"$2"
    (( ${#run[@]} > 0 )) || usage
    # Accept only known segments, once each, in their original order.
    next=0
    for name in "${run[@]}"; do
      found=''
      for (( i = next; i < ${#order[@]}; i++ )); do
        if [[ "${order[i]}" == "$name" ]]; then found=$i; break; fi
      done
      [[ -n "$found" ]] || { echo "Unknown or out-of-order segment: $name" >&2; usage; }
      next=$((found + 1))
    done
    ;;
  --shard)
    if ! (( $# == 2 )) || ! [[ "$2" =~ ^[1-9][0-9]*$ ]] || (( $2 >= ${#shards[@]} )); then usage; fi
    python3 scripts/check-emulator-shards.py
    if [[ "${shards[$2]}" == challenges ]]; then exec scripts/emulator-check.sh --challenges; fi
    exec scripts/emulator-check.sh --segments "${shards[$2]}"
    ;;
  *) usage ;;
esac
# ADB can briefly keep the first serial marked offline after the emulator exits.
# Start the separate camera fixture on its own port and retain the busy-port guard.
default_port=5580
if [[ "$camera" == imagefile:* ]]; then default_port=5584; fi
port=${ALARMOMENT_TEST_PORT_ANDROID:-$default_port}
[[ "$port" =~ ^55[5-9][02468]$ ]] || exit 2
export ANDROID_SERIAL=emulator-$port
abi=arm64-v8a
if [[ $(uname -m) == x86_64 ]]; then abi=x86_64; fi
image="system-images;android-36;google_apis;$abi"
apk=app/build/outputs/apk/debug/app-debug.apk
tests=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
[[ -f "$apk" && -f "$tests" ]] || { echo 'Build debug and debugAndroidTest first.'; exit 2; }
devices=$(adb devices)
if grep -q "^${ANDROID_SERIAL}[[:space:]]" <<<"$devices"; then echo 'Test port is in use.'; exit 2; fi
dir=$(mktemp -d "${TMPDIR:-/tmp}/alarmoment-test.XXXXXXXX")
export ANDROID_AVD_HOME="$dir"
export BRIDGE_TEMP_AVDS="$dir"
out=app/build/reports/emulator
mkdir -p "$out"
avd=BridgePreviewA
pid=''
logcat=''
is_ours() {
  local path
  path=$(adb emu avd path 2>/dev/null | sed -n 1p | tr -d '\r')
  [[ -d "$path" && "$path" -ef "$dir/$avd.avd" ]]
}
emulator_child_running() {
  local child
  for child in $(jobs -p); do
    if [[ "$child" == "$pid" ]] && kill -0 "$child" 2>/dev/null; then
      return 0
    fi
  done
  return 1
}
cleanup() {
  local result=$?
  if [[ -n "$logcat" ]]; then kill "$logcat" 2>/dev/null || true; fi
  if (( result != 0 )) && [[ -s "$dir/emulator.log" ]]; then
    echo "Last graphics and emulator diagnostics for the isolated device:" >&2
    grep -Ei 'Android emulator version|graphics backend|vulkan_mode|failed to initialize|fatal|segmentation fault' \
      "$dir/emulator.log" | tail -12 >&2 || true
  fi
  # Only stop the emulator this shell launched. ADB may be unresponsive at exit.
  if [[ -n "$pid" ]] && emulator_child_running; then
    echo "Stopping the disposable emulator."
    kill -TERM "$pid" 2>/dev/null || true
    for _ in {1..15}; do
      emulator_child_running || break
      sleep 1
    done
    if emulator_child_running; then
      echo "The disposable emulator did not shut down in 15 seconds." >&2
      kill -KILL "$pid" 2>/dev/null || true
      for _ in {1..5}; do
        emulator_child_running || break
        sleep 1
      done
    fi
    if emulator_child_running; then
      echo "Emulator still active. Keeping the temporary directory." >&2
      exit 1
    fi
    wait "$pid" 2>/dev/null || true
  fi
  rm -rf -- "$dir"
}
trap cleanup EXIT
avdmanager create avd --name "$avd" --package "$image" --device pixel_6 <<<no
emulator -avd "$avd" -port "$port" -no-window -no-audio -no-snapshot -no-boot-anim \
  -no-metrics -memory 2688 -cores 2 -gpu software -camera-back "$camera" > "$dir/emulator.log" 2>&1 &
pid=$!
for _ in {1..150}; do
  if ! kill -0 "$pid" 2>/dev/null; then tail -15 "$dir/emulator.log"; exit 1; fi
  if [[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; then break; fi
  sleep 2
done
is_ours || { echo "Emulator path mismatch"; exit 1; }
[[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" == 1 ]] || { echo 'Boot timed out'; exit 1; }
# The tests leave alarms set for fixed times, such as 7:00. If the phone's clock gets there, the alarm
# rings over whatever test is running. So the phone always starts between ten and eleven in the
# morning: the last of those times has passed, and the next one, 14:00, is hours away.
ahead=$((10 - 10#$(date -u +%H)))
if (( ahead < -12 )); then ahead=$((ahead + 24)); fi
# These names count the other way round: Etc/GMT-3 is three hours ahead.
zone=$(printf 'Etc/GMT%+d' "$((-ahead))")
# Android also sets its zone from the network, a moment after it has started. This command has turned
# that off when it returns. The setting behind it, auto_time_zone, only takes effect a little later.
adb shell cmd time_zone_detector set_auto_detection_enabled false
adb shell cmd alarm set-timezone "$zone"
[[ "$(adb shell date +%H | tr -d '\r')" == 1[01] ]] || { echo "The phone did not take the time zone $zone."; exit 1; }
accounts=$(adb shell dumpsys account | tr -d '\r' | sed -n 's/^ *Accounts: *\([0-9]*\) *$/\1/p')
[[ "$accounts" == 0 && "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]] || exit 1
adb shell input keyevent 224
adb shell wm dismiss-keyguard
adb shell settings put system screen_off_timeout 1800000
# A freshly booted emulator can stall its own launcher. Android then shows "Pixel Launcher isn't
# responding" over the app until someone taps it, and every focus check fails. Without the dialog
# Android restarts the stalled process instead. Each ANR is still in the event log (am_anr), and
# an ANR or crash in Alarmoment still ends its test.
adb shell settings put global hide_error_dialogs 1
# Keep the system event log with the results. Its input_focus lines name the window that held
# focus when a wait failed, and am_anr lines show stalled processes.
adb logcat -b events -b crash -v threadtime >"$out/logcat-$port.txt" 2>&1 &
logcat=$!

# What every thread of a stuck test is doing. The test itself runs on the "Instr" thread.
save_threads() {
  # The connection drops for a moment while it restarts with more access.
  adb root >/dev/null && sleep 3 && adb wait-for-device
  adb shell debuggerd -j "$(adb shell pidof "$app" | tr -d '\r')" > "$1" || true
  awk -v RS= '/^"(main|Instr)/' "$1" >&2
}
# The slowest class needs six minutes on GitHub, and twice that when its machine is slow. One that
# runs even longer is stuck, and would otherwise use up the whole job and end without saying where.
case_seconds=900
used=no
run_cases() {
  local suite=$1 selector log status=0
  shift
  used=yes
  selector="app.bridgealarm.$suite"
  if (( $# == 1 )); then selector="$selector#$1"; fi
  log="$out/$suite-$1.txt"
  timeout "$case_seconds" adb shell am instrument -w -r -e isolated yes -e class "$selector" \
    "$app.test/androidx.test.runner.AndroidJUnitRunner" </dev/null > "$log" || status=$?
  if (( status == 124 )); then
    echo "$suite was still running after $case_seconds seconds. The test and the app were at:" >&2
    save_threads "$out/$suite-$1-threads.txt"
    exit 1
  fi
  python3 scripts/verify-instrumentation.py "$log" "$suite" "$@" || { tail -55 "$log"; exit 1; }
}
# Give a segment an app without data. A cleared app also loses the pictures it added to the phone, in
# a background job that waits until Android has indexed its storage. On a phone that has just started,
# that can be a minute later, in the middle of a test that has added a picture. A new install has
# nothing to clear, so leave it alone until a test has used it.
clear_app() {
  [[ "$used" == yes ]] || return 0
  adb shell pm clear "$app"
  used=no
}
screens() {
  local name
  for name in "$@"; do
    adb exec-out run-as "$app" cat "files/$name.png" >"$out/$name.png"
    python3 -c 'import sys; sys.exit(open(sys.argv[1], "rb").read(8) != b"\x89PNG\r\n\x1a\n")' "$out/$name.png"
  done
}
access() {
  adb shell appops set "$app" SCHEDULE_EXACT_ALARM "$1"
  adb shell appops set "$app" USE_FULL_SCREEN_INTENT "$1"
}

# Install unless the first segment upgrades from a previous build.
previous="${ALARMOMENT_BETA10_APK:-}"
upgrade=no
if [[ -n "$previous" && "${run[0]}" == setup ]]; then upgrade=yes; fi
if [[ "$upgrade" == no ]]; then
  adb install -t "$apk"
  adb install -t "$tests"
fi

# The device state that later segments inherit from journeys: the six-event Studio calendar,
# airplane mode and English for the app. A shard that starts later recreates it once.
journeys_state=no
after_journeys() {
  [[ "$journeys_state" == no ]] || return 0
  ./scripts/seed-emulator.sh "$ANDROID_SERIAL"
  adb shell cmd connectivity airplane-mode enable
  adb shell cmd locale set-app-locales "$app" --user 0 --locales en
  journeys_state=yes
}

segment_qr() {
  adb shell cmd connectivity airplane-mode enable
  adb shell pm grant "$app" android.permission.CAMERA
  run_cases CameraPracticeTest scannedCodeFinishesWithoutOpeningItsContents
  screens library-qr qr-solved
  echo "Read a QR code offline without following the encoded link."
}

segment_live() {
  access allow
  adb shell pm grant "$app" android.permission.POST_NOTIFICATIONS
  run_cases LiveChallengesTest liveCode livePhrase liveMath liveCombo liveRandom livePhoto liveQr liveMemory liveSimple liveGif liveAiPhrases
  screens live-code live-phrase live-math live-combo live-random live-photo live-qr live-memory live-simple live-gif
  screens live-ai-phrase-1 live-ai-phrase-2 live-ai-phrase-3
  screens shutter-paused shutter-still-paused answer-start answer-after-minute
}

segment_setup() {
  # The first segment on a newly installed app. A tag build is opt-in because both APKs must use
  # the same development key.
  if [[ "$upgrade" == yes ]]; then
    signature() { apksigner verify --print-certs "$1" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p'; }
    signer=$(signature "$apk")
    [[ -n "$signer" && "$signer" == "$(signature "$previous")" ]] || { echo "The test signers differ."; exit 1; }
    info=$(aapt2 dump badging "$previous")
    grep -q "^package: name='app.bridgealarm.dev' versionCode='10' versionName='0.5.0-beta10'" <<<"$info"
    adb install -t "$previous"
    adb install -t "$tests"
    adb shell pm grant "$app" android.permission.POST_NOTIFICATIONS
    access allow
    run_cases BetaUpgradeTest seedBeta10
    adb install -r -t "$apk"
    run_cases BetaUpgradeTest verifyBeta10
    run_cases SetupJourneyTest upgradeWithHistoryDoesNotCoverExistingAlarms
    clear_app
    adb shell pm revoke "$app" android.permission.POST_NOTIFICATIONS
  fi
  run_cases RingThemeTest ringingUsesTheSameDarkColorBeforeDrawingEvenInDayMode
  run_cases RingLoadTest aReadFailureOffersRetryAndCloseWithoutDismissingAnAlarm
  screens ring-retry
  run_cases AllMigrationsTest schema1 schema2 schema3 schema4 schema5 schema6 schema7 schema8 schema9 schema10 schema11 schema12 schema13 schema14 saveAlarmResponsesDurably completedTodayOnALongSunday anAlarmAnsweredAfterMidnightBelongsToTheNewDay
  run_cases SeriesReadTest aClockEditWithOneReportedDatePreservesTheRestUntilSync aFailedReadPreservesDatesAndAShorterRuleActuallyRemovesThem aCancelledOccurrenceWinsOverItsSeries providerNeverTurnsAnOverlongTitleIntoAPartialAnswer
  access deny
  run_cases SetupJourneyTest skippingDoesNotRequestAnythingAndSetupCanBeReopened
  screens welcome timing notifications lock-screen over-apps clean-home
}

segment_journeys_a() {
  # Fresh start with the core grants and Calendar still denied.
  clear_app
  adb shell pm grant "$app" android.permission.POST_NOTIFICATIONS
  access allow
  run_cases AlarmJourneyTest personalSetupAndCancellableTest
  run_cases AlarmJourneyTest silentPracticeKeepsTypoAtFirstDifference
  run_cases AlarmJourneyTest groupsExplainConnectionBeforeRegistration
  run_cases AlarmJourneyTest writeFailureKeepsDraftAndRetryCreatesOneAlarm
  run_cases AlarmJourneyTest withNoSourceAndNoAccessNothingKeepsWatching
  run_cases AlarmJourneyTest nextAlarmActionsKeepTheSkippedDayAcrossRenameAndPractice
  screens next-personal skipped
  screens setup-summary calendar-consent first-launch settings test-active typo offline-groups draft-retry
  run_cases NavigationTest groupCountFollowsTheSelectedDestinationOnFoldAndUnfold
  screens badge-0 badge-1 badge-2 badge-3
  run_cases BubbleTest dueOnlyWhenInUse backgroundedDuringAnotherBubbleSkipsTheReservedReminder previewAndPause randomIntervalSurvivesReopen
  run_cases GroupReviewTest accountCreationNeedsAgreementAndGoogleIsOptional uncertainSubmissionAndRevisionConflictKeepTheReviewedEdit sharingRestrictionLeavesAccountControlsAvailable restoredIdentityMustReauthenticateForAccountChanges
  screens consent check-result stale-review
  run_cases FamilyModeTest refusesNetworkBeforeAChoiceAndKeepsPersonalModeAcrossRestart
  screens age-check age-safety age-personal
  ./scripts/seed-emulator.sh "$ANDROID_SERIAL"
  adb shell pm grant "$app" android.permission.READ_CALENDAR
  run_cases BridgeFlowsTest calendar
  run_cases BridgeFlowsTest restoreDefaultsAndCancel
  run_cases AlarmJourneyTest leadOnlyReviewAndGeminiReceipt
  run_cases BridgeFlowsTest phrases
  # Keep the synthetic schedule scrollable even on tall emulator profiles.
  adb shell wm size 1080x1780
  run_cases AlarmJourneyTest aSectionRetainsScrollAndReselectingItReturnsToTheTop
  adb shell wm size reset
  # The upgrade in segment_setup already ran this check when it installed the previous build.
  if [[ "$upgrade" == no ]]; then run_cases SetupJourneyTest upgradeWithHistoryDoesNotCoverExistingAlarms; fi
  screens category calendar-title prefix confirm calendars agenda smart fixed personal-home defaults-confirm lead-review advance-calendar gemini-verified calendar-home current-status
  access deny
  run_cases AlarmJourneyTest accessDeniedNeverShowsAnArmedTime
  screens needs-access pending-alarms why-calendar
  access allow
}

segment_journeys_b() {
  # Standalone Spanish 200% dark-mode pass plus offline audio/delivery checks.
  is_ours || exit 1
  clear_app
  adb shell pm grant "$app" android.permission.POST_NOTIFICATIONS
  access allow
  ./scripts/seed-emulator.sh "$ANDROID_SERIAL"
  adb shell pm grant "$app" android.permission.READ_CALENDAR
  adb shell wm size 840x1910
  adb shell settings put system font_scale 2.0
  adb shell cmd uimode night yes
  adb shell cmd locale set-app-locales "$app" --user 0 --locales es
  sleep 1
  run_cases DisplayTest spanishDarkAndLargeType
  screens es-home es-bubbles es-calendars es-groups es-settings es-welcome es-welcome-end es-over-apps es-summary
  # The first-week mascot line and check-in in Spanish at 200% on a 360 dp wide phone.
  adb shell wm size 945x2100
  run_cases FirstWeekTest mascotFollowsTheClockAndAlarmState
  screens mascot-evening-es mascot-morning-es check-in-es
  adb shell wm size reset
  adb shell settings put system font_scale 1.0
  adb shell cmd uimode night no
  adb shell cmd locale set-app-locales "$app" --user 0 --locales en
  adb shell cmd connectivity airplane-mode enable
  run_cases AudioSessionTest firstEditCanBeatServiceStartup onlyTheActiveAlarmCanPauseOrResume pendingSaveHasItsOwnShortGuard
  run_cases AlarmDeliveryTest detectsOverlappingAlarmPlayers
  run_cases AlarmDeliveryTest gradualVolumeReachesFullPlayerGainWithoutChangingTheAlarmStream
  run_cases AlarmDeliveryTest silentRingerBackAndHomeKeepOneLiveChallenge
  screens silent-locked silent-resumed
  run_cases AlarmDeliveryTest alarmsOnlyDoNotDisturbAllowsTheChallenge
  screens dnd-locked dnd-resumed
  for check in independentAlertRecoversOnce independentAlertClearsOnSnooze independentAlertClearsOnStop blockedNotificationsDoNotClaimBackupSound; do
    if [[ "$check" == blocked* ]]; then adb shell pm revoke "$app" android.permission.POST_NOTIFICATIONS; fi
    run_cases AlarmDeliveryTest "$check"
  done
  screens backup-alarm
  journeys_state=yes
}

segment_display() {
  after_journeys
  # The system grant and the user's in-app switch are independent. Exercise both on an empty phone.
  is_ours || exit 1
  clear_app
  adb shell pm grant "$app" android.permission.POST_NOTIFICATIONS
  access allow
  adb shell appops set "$app" SYSTEM_ALERT_WINDOW allow
  # The whole class runs. overAppsAccessAloneOpensTheChallenge denies full-screen access itself and
  # restores it: Play installs on Android 14+ often lack it, and Display over other apps must suffice.
  run_cases AlarmDisplayTest turnedOffLeavesTheAlertInFront undecidedLeavesTheAlertInFrontEvenWithAccess turnedOnOpensTheChallengeOnce visibleAppAlwaysOpensTheChallenge overAppsAccessAloneOpensTheChallenge \
    reopeningAfterAndroidClosedTheChallengeKeepsTheAnswer refusedDirectStartOpensWithTheAssist callKeepsTheAlertInFront \
    openEvenDuringCallsOpensTheChallenge manualOpenDuringTheRetryIsNotAssisted \
    anUpdateWithAccessKeepsOpeningOverApps anUpdateWithBubblesOnScreenStaysUndecided
  screens alarm-banner alarm-from-alert alarm-over-apps alarm-in-app
  run_cases AlarmDisplayConsentTest grantedAccessStaysOffUntilTurnedOnAndCanBeTurnedOff
  run_cases AlarmDisplayConsentTest openingDuringCallsIsOfferedOnlyWhileOpeningOverApps
  screens alarm-interrupt-consent
  adb shell appops set "$app" USE_FULL_SCREEN_INTENT deny
  run_cases AlarmDisplayConsentTest losingFullScreenAccessDoesNotPreventTurningOffInterruptions
  run_cases AlarmDisplayConsentTest scheduledTestWarnsBeforeAskingToLockAndCanStillBeCancelled
  screens test-screen-access
  adb shell appops set "$app" USE_FULL_SCREEN_INTENT allow
  adb shell appops set "$app" SYSTEM_ALERT_WINDOW default
}

start_studio() {
  after_journeys
  # Start each Studio segment with a fresh profile and the seeded offline calendar.
  is_ours || exit 1
  clear_app
  adb shell pm grant "$app" android.permission.POST_NOTIFICATIONS
  access allow
  adb shell cmd locale set-app-locales "$app" --user 0 --locales ""
}

segment_studio_a1() {
  start_studio
  run_cases StudioTest firstGuideCanBeSkippedCompletedAndReplayed eachCalendarsTutorialOpensTheViewItTeaches searchForAChallengeAndStartSilentPractice deviceDefaultSpanishOverrideAndReturn setupOpensSystemSoundControlsAndPreservesMode
  screens toolbox tool-tip tool-replay tutorial-calendars tutorial-search spanish-alarmoment spanish-utilities do-not-disturb system-sounds
  run_cases PolishFlowsTest quickSoundTestRingsInFifteenSecondsAndCanBeCancelled ringWarningStaysHiddenOnAHealthyPhoneAndNamesMissingLockScreenAccess describeItFillsANewAlarmWithoutSavingIt duplicateCreatesASecondEditableRow deletingAPersonalAlarmAsksFirst
  screens sound-test-quick ring-warning describe-filled duplicate-editor duplicate-rows card-actions delete-confirm
  run_cases MultiAlarmAssistantTest aRequestAboutAntibioticsNamesAllThreeAlarms anEightHourSeriesBecomesThreeTitledDailyAlarms threeDraftsRemoveOneCreateTwoThenUndo
  screens multi-antibiotics multi-series multi-review multi-created
  run_cases InterfaceTest spanishLayoutKeepsTheContactAndControlsReachable
  screens spa-home spa-more spa-author
  run_cases InterfaceTest developerAddressCanBeCopiedAndPoliciesOpenOffline
  screens about-author about-contact
  run_cases EditorLayoutTest selectAClockAndRepeatKeepTheDraftAndCancelCleanly
  screens editor-clock editor-challenges
  run_cases EditorLayoutTest choosingSomethingElseEndsTyping
  adb shell settings put secure show_ime_with_hard_keyboard 1
  run_cases EditorLayoutTest spanishEditorKeepsActionsVisibleWithTheKeyboard
  screens editor-es editor-keyboard
  adb shell settings put secure show_ime_with_hard_keyboard 0
  run_cases OpeningTipsTest spacedTipsSurviveRotationAndCanBeTurnedOff
  screens opening-tip
  run_cases TipsTest geminiCalendarTipOpensFromSettingsInEnglishAndSpanish
  screens tips-en tips-prefixes-en tips-es
  run_cases CategorySceneTest selectingAndRemovingACategoryChangesOnlyItsOwnScreen
  screens category-choices category-photo category-alarm
  run_cases FinishedAlarmTest aCompletedDailyAlarmStaysEditableAtItsNextTime aFinishedOneTimeAlarmCanBeEditedWithoutRearmingItOnCancel
  screens daily-again recent-reuse
  # Birthdays come from Contacts alone; no calendar access is granted here.
  adb shell pm revoke "$app" android.permission.READ_CALENDAR
  adb shell pm grant "$app" android.permission.READ_CONTACTS
  run_cases BirthdayFlowTest birthdaysFromContactsRingWithoutCalendarAccess
  screens birthdays-turn-on birthdays-on
  run_cases BirthdayFlowTest hiddenBirthdaysStayHiddenWithoutCalendarAccess
  screens birthdays-hidden
  adb shell pm revoke "$app" android.permission.READ_CONTACTS
  # With Contacts access gone, the saved birthday calendar can still be turned off.
  run_cases BirthdayFlowTest birthdayAlarmsCanBeTurnedOffWithoutContactsAccess
  screens birthdays-turn-off
  # AI screens against a stand-in service. Calendar access lets it offer to plan a wake-up.
  adb shell pm grant "$app" android.permission.READ_CALENDAR
  # Allows Contacts itself partway through, so it is revoked again afterwards.
  run_cases BirthdayFlowTest allowingContactsLaterStartsWatchingThem
  adb shell pm revoke "$app" android.permission.READ_CONTACTS
  run_cases AiAssistFlowTest consentThenTitledDraftsWithPhrasesToCreate failuresKeepTheDraftListAndTheReportButton anAnswerStillArrivesAfterTheScreenIsRebuilt writeWithAiFillsAPhraseForANewAlarm ideasAreForTheNameAndToneOnScreen planningTomorrowDraftsAWakeUpFromEvents
  screens ai-consent ai-drafts ai-phrases ai-phrases-kept ai-plan
  run_cases AiRingsTest anAlarmHasItsNextPhraseReadyUntilAiPhrasingIsOff examplesSayWhyThereAreNone repeatedCalendarEventsGetAnotherPhraseEachTime \
    aDraftsOwnPhraseCountsOnceItsAlarmIsSaved onlyCreatedDraftsBringTheirPhrases theLastPhraseCanBeReportedWhenNoneIsWaiting anotherToneRingsOnceItsPhrasesArrive anAnswerFromBeforeTurningItOffIsNotKept aRingsPhraseIsForgottenWhenItsAlarmIsDone
  screens ai-phrasing-off ai-phrasing-consent ai-phrasing-alarm ai-phrasing-next ai-phrasing-last ai-phrasing-offline ai-phrasing-calendar ai-phrasing-report
  adb shell settings put system font_scale 2.0
  run_cases AiAssistSpanishTest spanishAiScreensFitLargeText spanishNewPhrasesAndTheBadgeFitLargeText
  screens ai-es-switch ai-es-phrasing-consent ai-es-drafts ai-es-report ai-es-phrasing-off ai-es-phrasing ai-es-phrasing-next account-premium-es
  adb shell settings put system font_scale 1.0
  adb shell pm revoke "$app" android.permission.READ_CALENDAR
}

segment_studio_a2() {
  start_studio
  # Sets and restores Android's animator scale itself for the memory sparkle case.
  run_cases FirstWeekTest yesHidesTheCheckInForGoodAndSuggestsBubblesOnce somethingWentWrongOpensAlarmSetupAndOffersAnEmailOnReturn mascotFollowsTheClockAndAlarmState memoryPracticeFinishesWithAndWithoutAnimations
  screens check-in-en check-in-tip check-in-report mascot-evening-en mascot-morning-en
  run_cases PauseAndQuickTest pauseShowsTheDateAndResumeRestoresTheNextAlarm quickFifteenMinutesCreatesAOneTimeAlarm stillAwakeSwitchPersistsAndImUpCancelsTheCheck onlyThisAppsCurrentPromptOrAWaitingCheckCanBeConfirmed
  screens pause-until quick-reminders awake-switch awake-check
  run_cases FindAlarmTest findTodaysDailyAlarmEvenWhenSomethingElseRingsFirst
  screens find-name find-completed
  run_cases FindAlarmTest savingADailyAlarmKeepsEveryFilterThatStillApplies
  adb shell wm size 862x1850
  adb shell settings put system font_scale 2.0
  adb shell cmd uimode night yes
  adb shell settings put secure show_ime_with_hard_keyboard 1
  run_cases FindAlarmTest spanishSearchCanBeClearedAndCancelled
  screens find-keyboard find-empty
  run_cases BubblePresetsTest spanishPresetsFitWithLargeType
  screens bubbles-es-empty bubble-presets-es-large bubble-presets-es-custom bubble-editor-es-controls bubbles-es-list
  run_cases ChallengeLibraryTest spanishCardsAndDefaultsStayReachableWithLargeType
  screens library-spanish
  adb shell settings put secure show_ime_with_hard_keyboard 0
  adb shell settings put system font_scale 1.0
  adb shell wm size reset
  adb shell cmd uimode night no
  run_cases AlarmAdvanceTest theEditorAndAndroidAgreeOnHoursMinutesAndSeconds dailyPreviewMovesOnWhenItsSecondPassesWithoutScheduling
  screens advance-picker advance-editor advance-home
  run_cases AlarmVolumeTest chooseASoftStartAndKeepTheAndroidAlarmLevel theVisibleSliderTracksAndroidWithoutReopeningSettings onlyWarnForAnActiveAlarmWhenAndroidIsMuted
  screens gradual-volume alarm-muted challenge-pause sound-checklist
  run_cases AudioOutputSettingsTest outputSurvivesRecreationInEnglishAndSpanish
  screens audio-output-en audio-output-es
  run_cases HomeViewsTest anAlarmCanGetANewCategoryWithoutConnectingACalendar aFilterChangesOnlyTheListAndViewPreferencesSurviveRecreation anOldByEventViewMovesToCalendarsWithANoticeShownOnce
  screens color-picker category-icons personal-category home-compact home-categories home-filter home-filtered home-cards-categories events-moved-notice calendars-by-event
  run_cases HomeCardsTest aHeldCategoryMovesAndEveryListKeepsItsNewPlace recentFoldsAndStaysFolded theNextAlarmShowsTheScreenItWillRingWith
  screens home-view-options category-held category-moving category-moved category-folded recent-open recent-folded home-help
  screens next-midnight next-hero-horizon next-hero-midnight next-hero-focus next-hero-classic next-hero-aurora next-hero-coast next-hero-dawn
  screens next-strip-horizon next-strip-midnight next-strip-focus next-strip-classic next-strip-aurora next-strip-coast next-strip-dawn
  run_cases EmojiPickerTest keyboardAndGridShareTheSavedPicture theCalendarPageStaysReadableInPaleColors
  run_cases CalendarColorTest readsFreshColorAndToleratesMissingColumn
  # What happens after an alarm. These set and restore the media volume, the rotation and the light,
  # and leave camera access allowed.
  run_cases AfterTest manualEditPreservesActionsAndAssistantStartsEmpty tryRoutinePostsSilentNamedNotification turningThePhoneDoesNotStartOver aMissingAppIsExplainedInsteadOfOfferedAgain theLightWaitsForTheChallengeCamera
  run_cases AppearanceFlowTest switchingModesKeepsSettingsOpen aChoiceMadeBeforeAnAndroidUpdateStillApplies
  run_cases ButtonShapeTest wordsThatWrapKeepTheirEdges
}

segment_studio_b1a() {
  start_studio
  run_cases TeamGroupTest addTwoNamesCheckDuplicatesAndReviewInvitations oneGroupHasOneAlarmAndSeparateParticipantControls scheduledGroupExplainsLocalScreenAccessWithoutChangingReceipts
  screens group-screen-access
  screens group-create group-invite-review group-delivery group-members
  run_cases StudioBubblesTest independentMessagesStylesPauseAndRemoval
  screens bubbles-list bubbles-style bubbles-minimum bubbles-opaque bubbles-faded-text bubbles-speed bubble-preview
  run_cases BubblePresetsTest presetsChangeOnlyTheLookAndCustomSurvivesRelaunch
  screens bubble-preset-high_contrast bubble-preset-playful bubble-preset-soft_pill bubble-preset-minimal_corner bubble-preset-custom
  run_cases BubbleMotionTest liveAndPreviewCrossTheSameFractionAtEachSpeed textOpacityFadesOutlineAndLettersTogether
  run_cases BubbleLightingTest switchingLightTargetsRestoresEachOriginalOpacity
  run_cases BubbleFeaturesDeviceTest directionPadSelectsEveryPath safeTextRectangleStaysInsideEveryPath widgetShowsTotalAndOverflowAtDoubleFontSize widgetNamesEachReminderWithItsCountDayAndNight burstFitsTheLongestReminderAtDoubleFontSize
  screens bubble-widget-110-40-day bubble-widget-110-40-night bubble-widget-236-60-day bubble-widget-236-60-night bubble-widget-236-150-day bubble-widget-236-150-night bubble-widget-320-250-day bubble-widget-320-250-night
  # Home-screen widget text and its + button, and the Quick Settings tile. The tile case sets and
  # restores its own Display over other apps access.
  run_cases HomeShortcutsFlowTest widgetFollowsTheScheduleAndPlusOpensANewAlarm tileSharesThePauseAndResumesOnlyThoseReminders aServiceStartCancelledBeforeItRunsDoesNotCrash plusLeavesSilentPracticeForTheEditor widgetLayoutsKeepTheAlarmVisibleAtEverySize
  screens widget-new-alarm
  screens widget-110-40-1x-day widget-110-40-1x-night widget-110-40-2x-day widget-110-40-2x-night widget-150-60-1x-day widget-150-60-1x-night widget-150-60-2x-day widget-150-60-2x-night widget-210-60-1x-day widget-210-60-1x-night widget-210-60-2x-day widget-210-60-2x-night widget-210-110-1x-day widget-210-110-1x-night widget-210-110-2x-day widget-210-110-2x-night widget-250-180-1x-day widget-250-180-1x-night widget-250-180-2x-day widget-250-180-2x-night widget-320-250-1x-day widget-320-250-1x-night widget-320-250-2x-day widget-320-250-2x-night
  run_cases StudioAssistantTest mixedLanguageChangesRequireExplicitSaveAndKeepTomorrow
  screens smart-draft review-date scheduled-smart-alarm
  run_cases SmartDraftTest spokenTimeWarnsOfAnOverlapAndKeepsItsExactAdvanceThroughSave
  screens smart-overlap smart-early smart-saved
  run_cases SmartDraftTest previewMovesToTomorrowWhenTheAdvanceExpiresWithoutSaving
  run_cases StudioSceneTest dawnAndImportedPhotoCanBePreviewedAndRemoved
  screens dawn-scene scene-choices photo-scene
  run_cases LandscapePacingTest slowLandscapeLeavesRoomForInput
  run_cases AnimatedSceneTest bothLandscapesMovePauseAndRespectAStoredOptOut androidRemoveAnimationsPausesAnOpenScene
  screens aurora coast motion
}

segment_studio_b1b() {
  start_studio
  run_cases ScenePauseTest shortWindowsAlwaysOfferPause switchingToMathKeepsAnExplicitPause completingTheCodeKeepsAnExplicitPause \
    resumingSoundKeepsTheAnswerFieldInPlace resumingSoundKeepsTheMemoryCardsInPlace \
    aWrappedSoundStatusPreservesTheAnswerFieldAtDoubleTextSize shortLandscapeKeepsThePromptAndSoundBesideTheAnswer
  # The battery and animation cases set and restore Android's own switches.
  run_cases GifSceneTest nativeDecoderAcceptsTheCleanedClipWithoutItsMetadata newClipsPlayAndTheSwitchHoldsThemStill thumbnailRecoveryKeepsAnImportButRemovalCancelsIt theSampleClockStaysReadableOnALightClip \
    aClipKeepsPlayingInBatterySaver aClipPlaysWithAndroidAnimationsOff addingAStillClipAgainPlaysIt anAnimatedWebpPlays aClipWithTheWrongFileTypeStillPlays
  screens gif-settings gif-live gif-option
  run_cases CompleteChallengeTest copyCodeAfterAnIncorrectAttempt copyPhraseAfterCorrectingOneCharacter \
    solveVisibleCalculation randomPicksOneKeyboardChallenge combinationKeepsItsSecondStepAcrossRecreation \
    matchAllAnimalPairs
  screens challenge-phrase challenge-combo
  run_cases CameraPracticeTest photoCanSwitchToMathWithoutCameraAccess
  run_cases CameraPracticeTest denyingCameraKeepsMathAvailableWithoutAnotherPrompt
  screens camera-denied
  run_cases CameraPracticeTest practiceGuideActionsAreReadableOnAlarmBackground
  run_cases CameraPracticeTest matchingCardsStayRevealedOnRotation
  screens math-alternative camera-opt-in memory-guide memory-pairs
  adb shell pm grant "$app" android.permission.CAMERA
  run_cases CameraPracticeTest shutterEndsPractice
  run_cases CameraPracticeTest qrHelpAndFallbackAreAvailable
  screens photo-shutter qr-scanning
}

segment_studio_b2() {
  start_studio
  run_cases AccountabilityFlowTest aLockedAlarmCannotBeEditedPausedOrDeleted theCheatBannerShowsTheExactMessageAndHasNoClose theGuardExplainsItselfBeforeAndroidSettingsOpen
  screens edit-lock cheat-banner guard-disclosure
  run_cases StrictCheckEditorTest intervalAndWindowAreValidatedInEnglish intervalAndWindowAreValidatedInSpanish
  run_cases AccountProfileFlowTest ownAndFriendProfilesStayOnThisPhoneAndClearOnDelete importedPhotoIsSquareSmallAndWithoutLocation privateCardRoundTripsOnThisPhone editorSavesDisplayNameAndIllustration accountShowsLocalNameAndEditButton onlyPremiumAccountsShowTheBadge transferDialogSendsAndOpensAFriendCard spanishLabelsForProfileAndPrivateTools
  screens profile-editor private-card profile-editor-es private-transfer-es account-premium groups-premium
  # Add two synthetic calendars from independent on-device accounts. The emulator is discarded.
  tables='content://com.android.calendar'
  start=$(date +%s)
  for label in River Forest; do
      account="$label@example.invalid"
      adapter="caller_is_syncadapter=true&account_name=$label%40example.invalid&account_type=LOCAL"
      adb shell "content insert --uri '$tables/calendars?$adapter' --bind account_name:s:$account --bind account_type:s:LOCAL --bind name:s:$account --bind calendar_displayName:s:$label --bind ownerAccount:s:$account --bind sync_events:i:1 --bind visible:i:1 --bind calendar_access_level:i:700 --bind calendar_color:i:-15965606 --bind calendar_timezone:s:America/Los_Angeles"
      cal=$(adb shell "content query --uri '$tables/calendars' --where \"name='$account'\" --projection _id" |tr -d '\r')
      [[ "$cal" =~ ^Row:\ 0\ _id=([0-9]+)$ ]] || exit 1
      cal="${BASH_REMATCH[1]}"
      at=$(((start + 21600 + 1800*cal)*1000))
      end=$((at+1800000))
      adb shell "content insert --uri '$tables/events?$adapter' --bind calendar_id:i:$cal --bind _sync_id:s:alarmoment_$label --bind uid2445:s:alarmoment_$account --bind title:s:'Alarmoment $label hike' --bind dtstart:l:$at --bind dtend:l:$end --bind eventTimezone:s:America/Los_Angeles --bind eventStatus:i:1"
  done
  adb shell pm grant "$app" android.permission.READ_CALENDAR
  run_cases StudioCalendarsTest multipleCalendarsHideAndReopenWithoutLosingAlarms
  screens connected-calendars hide-calendar filtered-agenda filtered-events combined-agenda single-event-edit single-event-saved
  # Rename only the two disposable calendars. Their accounts, source IDs and event times stay put.
  for label in River Forest; do
      adapter="caller_is_syncadapter=true&account_name=$label%40example.invalid&account_type=LOCAL"
      adb shell "content update --uri '$tables/calendars?$adapter' --where \"account_type='LOCAL' AND name='$label@example.invalid'\" --bind calendar_displayName:s:Plans"
  done
  run_cases CalendarNamesTest chooseOneOfTwoCalendarsWithTheSameName
  screens calendar-names names-in-agenda
  run_cases ChallengeLibraryTest practiceAndDefaultAreSeparateFromCalendarPhrases
  screens challenge-library calendar-phrases
  run_cases ChallengeLibraryTest practiceADraftWithoutReplacingTheSavedPhrase
  run_cases StudioBackupTest encryptedFileRequiresAdultChoiceAndRestoresPausedOnlyOnce
  screens backup-tools
  start_studio
  adb shell pm grant "$app" android.permission.READ_CALENDAR
  adb shell settings put system font_scale 2.0
  run_cases AllDayCalendarFlowTest configureAllDayAlarmsInEnglishAndSpanish
  screens all-day-en all-day-es
  adb shell settings put system font_scale 1.0
}

segment_group_reminder() {
  after_journeys
  # The local membership fixture requires a fresh app and an offline APK.
  clear_app
  adb shell pm grant "$app" android.permission.POST_NOTIFICATIONS
  access allow
  run_cases GroupReminderFlowTest oneGuestChangesAndRestoresOnlyThisPhonesNextAlert
  screens group-local-time group-local-saved group-expired
}

segment_category_fold() {
  after_journeys
  # Large category sections on a separate fixture, including queued alarms beyond the phone limit.
  is_ours || exit 1
  clear_app
  adb shell pm grant "$app" android.permission.POST_NOTIFICATIONS
  access allow
  run_cases CategoryFoldTest collapseALongSectionKeepTheNextAlarmAndFindHiddenMatches
  screens categories-expanded categories-pinned categories-collapsed categories-all category-search
}

segment_spanish_welcome() {
  after_journeys
  # Verify Spanish first launch with no app grants, then honor the system's reduced motion setting.
  is_ours || exit 1
  clear_app
  adb shell cmd locale set-app-locales "$app" --user 0 --locales es
  run_cases SpanishWelcomeTest skipTheIntroductionAndCreateASilentReminder
  screens welcome-es bubble-controls-es bubble-preview-es
  adb shell cmd locale set-app-locales "$app" --user 0 --locales en
  adb shell settings put global animator_duration_scale 0
  run_cases ReducedBubbleTest reducedMotionKeepsTheReminderVisibleWithoutDriftingOrPulsing
}

segment_bubble_overlay() {
  after_journeys
  # spanish_welcome leaves Android's animations off for the rest of the run.
  adb shell settings put global animator_duration_scale 0
  # Only the developer build has the optional overlay. Exercise it on the isolated launcher.
  is_ours || exit 1
  clear_app
  adb shell appops set "$app" SYSTEM_ALERT_WINDOW allow
  run_cases BubbleWindowTest overlayRespectsTextAndBackgroundOpacityIndependently
  run_cases BubbleDotsTest persistentCircleShowsTheCountOpensAndLeavesWhenHidden
  adb shell appops set "$app" SYSTEM_ALERT_WINDOW default
}

for name in "${run[@]}"; do
  echo "Segment $name"
  "segment_$name"
done
if [[ "$camera" == emulated ]]; then
  echo "Android journeys passed on the disposable API 36 emulator: ${run[*]}."
fi
