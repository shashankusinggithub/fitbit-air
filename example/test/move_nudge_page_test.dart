import 'package:fitbit_air_example/move_nudge/move_nudge_page.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  const channel = MethodChannel('move_nudge');
  late List<String> calls;
  late Map<String, Object?> status;

  setUp(() {
    calls = [];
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
}
