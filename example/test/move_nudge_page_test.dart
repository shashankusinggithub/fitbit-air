import 'package:fitbit_air_example/move_nudge/move_nudge_page.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel('move_nudge');
  late List<String> calls;
  late Map<String, Object?> status;
  late Map<String, int> settings;
  Map<Object?, Object?>? saved;

  setUp(() {
    calls = [];
    saved = null;
    settings = {
      'sittingThresholdMinutes': 45,
      'sittingStepLimit': 100,
      'resetWalkSteps': 250,
      'resetWalkWindowMinutes': 5,
    };
    status = {
      'running': false,
      'status': 'Sitting 12 min',
      'connection': 'Connected to Google Health',
      'backgroundAllowed': true,
    };
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
          calls.add(call.method);
          if (call.method == 'start') status['running'] = true;
          if (call.method == 'stop') status['running'] = false;
          if (call.method == 'saveSettings') {
            final values = call.arguments as Map<Object?, Object?>;
            if ((values['sittingThresholdMinutes']! as int) < 15) {
              throw PlatformException(
                code: 'INVALID_SETTING',
                message: 'Sitting threshold must be 15–180 minutes.',
              );
            }
            saved = values;
          }
          if (call.method == 'settings') return settings;
          return call.method == 'status' ? status : null;
        });
  });

  tearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, null);
  });

  Future<void> show(WidgetTester tester) async {
    await tester.pumpWidget(const MaterialApp(home: MoveNudgePage()));
    await tester.pumpAndSettle();
  }

  testWidgets('shows the status line and the connection', (tester) async {
    await show(tester);
    expect(find.text('Sitting 12 min'), findsOneWidget);
    expect(find.text('Connected to Google Health'), findsOneWidget);
    expect(find.byKey(const ValueKey('move-nudge-background')), findsNothing);
  });

  testWidgets('starting and stopping nudges goes through the channel', (
    tester,
  ) async {
    await show(tester);
    await tester.tap(find.byKey(const ValueKey('move-nudge-start')));
    await tester.pumpAndSettle();
    expect(calls, contains('start'));
    await tester.tap(find.byKey(const ValueKey('move-nudge-stop')));
    await tester.pumpAndSettle();
    expect(calls, contains('stop'));
  });

  testWidgets('connect and test nudge call the channel', (tester) async {
    await show(tester);
    await tester.tap(find.byKey(const ValueKey('move-nudge-connect')));
    await tester.tap(find.byKey(const ValueKey('move-nudge-test')));
    await tester.pumpAndSettle();
    expect(calls, containsAll(['connect', 'testNudge']));
  });

  testWidgets('offers background permission only when it is missing', (
    tester,
  ) async {
    status['backgroundAllowed'] = false;
    await show(tester);
    await tester.tap(find.byKey(const ValueKey('move-nudge-background')));
    await tester.pumpAndSettle();
    expect(calls, contains('allowBackground'));
  });

  testWidgets('the AppBar button opens the Move Nudge page', (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(appBar: AppBar(actions: const [MoveNudgeButton()])),
      ),
    );
    await tester.tap(find.byKey(const ValueKey('nav-move-nudge')));
    await tester.pumpAndSettle();
    expect(find.byType(MoveNudgePage), findsOneWidget);
  });

  Finder setting(String key) => find.byKey(ValueKey('move-nudge-setting-$key'));

  testWidgets('shows the saved sitting settings', (tester) async {
    await show(tester);
    expect(
      tester
          .widget<TextField>(setting('sittingThresholdMinutes'))
          .controller!
          .text,
      '45',
    );
    expect(
      tester.widget<TextField>(setting('resetWalkSteps')).controller!.text,
      '250',
    );
  });

  testWidgets('saving sends every sitting setting as a number', (tester) async {
    await show(tester);
    await tester.enterText(setting('sittingThresholdMinutes'), '30');
    await tester.scrollUntilVisible(
      find.byKey(const ValueKey('move-nudge-save')),
      200,
      scrollable: find.byType(Scrollable).first,
    );
    await tester.tap(find.byKey(const ValueKey('move-nudge-save')));
    await tester.pumpAndSettle();
    expect(saved, {
      'sittingThresholdMinutes': 30,
      'sittingStepLimit': 100,
      'resetWalkSteps': 250,
      'resetWalkWindowMinutes': 5,
    });
    expect(find.text('Saved. Used from the next check.'), findsOneWidget);
  });

  testWidgets('a value out of range shows why it was refused', (tester) async {
    await show(tester);
    await tester.enterText(setting('sittingThresholdMinutes'), '5');
    await tester.scrollUntilVisible(
      find.byKey(const ValueKey('move-nudge-save')),
      200,
      scrollable: find.byType(Scrollable).first,
    );
    await tester.tap(find.byKey(const ValueKey('move-nudge-save')));
    await tester.pumpAndSettle();
    expect(saved, isNull);
    expect(
      find.text('Sitting threshold must be 15–180 minutes.'),
      findsOneWidget,
    );
  });
}
