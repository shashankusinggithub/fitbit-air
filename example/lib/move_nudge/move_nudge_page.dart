import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

/// Opens [MoveNudgePage]; Air Relay's AppBar shows it next to About.
class MoveNudgeButton extends StatelessWidget {
  const MoveNudgeButton({super.key});

  @override
  Widget build(BuildContext context) => IconButton(
    key: const ValueKey('nav-move-nudge'),
    tooltip: 'Move Nudge',
    icon: const Icon(Icons.directions_walk),
    onPressed: () => Navigator.of(
      context,
    ).push(MaterialPageRoute<void>(builder: (_) => const MoveNudgePage())),
  );
}

/// Move Nudge: connect Google Health, start or stop sitting nudges, see the
/// status line and send a test nudge. The work runs natively behind the
/// `move_nudge` channel (`com.movenudge.app.MoveNudgeChannel`).
class MoveNudgePage extends StatefulWidget {
  const MoveNudgePage({super.key});

  @override
  State<MoveNudgePage> createState() => _MoveNudgePageState();
}

/// The editable sitting settings: channel key, label and unit.
const _settingFields = [
  ('sittingThresholdMinutes', 'Nudge after sitting', 'min'),
  ('sittingStepLimit', 'Counts as sitting below', 'steps'),
  ('resetWalkSteps', 'A walk resets it at', 'steps'),
  ('resetWalkWindowMinutes', 'Within', 'min'),
];

class _MoveNudgePageState extends State<MoveNudgePage>
    with WidgetsBindingObserver {
  static const _channel = MethodChannel('move_nudge');

  bool _running = false;
  String? _status;
  String? _connection;
  bool _backgroundAllowed = true;
  String? _error;
  final _settings = {
    for (final (key, _, _) in _settingFields) key: TextEditingController(),
  };
  String? _settingsMessage;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    unawaited(_refresh());
    unawaited(_loadSettings());
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    for (final controller in _settings.values) {
      controller.dispose();
    }
    super.dispose();
  }

  Future<void> _loadSettings() async {
    try {
      final values = await _channel.invokeMapMethod<String, int>('settings');
      if (!mounted || values == null) return;
      setState(() {
        values.forEach((key, value) => _settings[key]?.text = '$value');
      });
    } on PlatformException catch (error) {
      if (mounted) setState(() => _settingsMessage = error.message);
    }
  }

  Future<void> _saveSettings() async {
    final values = <String, int>{};
    for (final (key, label, _) in _settingFields) {
      final value = int.tryParse(_settings[key]!.text.trim());
      if (value == null) {
        setState(() => _settingsMessage = '$label needs a whole number.');
        return;
      }
      values[key] = value;
    }
    try {
      await _channel.invokeMethod<void>('saveSettings', values);
      if (mounted) {
        setState(() => _settingsMessage = 'Saved. Used from the next check.');
      }
    } on PlatformException catch (error) {
      if (mounted) setState(() => _settingsMessage = error.message);
    }
  }

  /// Back from Google's consent screen or the battery dialog: show the outcome.
  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) unawaited(_refresh());
  }

  Future<void> _refresh() async {
    try {
      final values = await _channel.invokeMapMethod<String, Object?>('status');
      if (!mounted || values == null) return;
      setState(() {
        _running = values['running'] == true;
        _status = values['status'] as String?;
        _connection = values['connection'] as String?;
        _backgroundAllowed = values['backgroundAllowed'] != false;
        _error = null;
      });
    } on PlatformException catch (error) {
      if (mounted) setState(() => _error = error.message ?? error.code);
    }
  }

  Future<void> _call(String method) async {
    try {
      await _channel.invokeMethod<void>(method);
    } on PlatformException catch (error) {
      if (mounted) setState(() => _error = error.message ?? error.code);
      return;
    }
    await _refresh();
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Scaffold(
      appBar: AppBar(title: const Text('Move Nudge')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          Text(
            _status ?? 'No check yet',
            key: const ValueKey('move-nudge-status'),
            style: theme.textTheme.headlineSmall,
          ),
          const SizedBox(height: 4),
          Text(_running ? 'Nudges are on' : 'Nudges are off'),
          if (_connection != null) ...[
            const SizedBox(height: 4),
            Text(_connection!),
          ],
          if (_error != null) ...[
            const SizedBox(height: 8),
            Text(_error!, style: TextStyle(color: theme.colorScheme.error)),
          ],
          const SizedBox(height: 24),
          OutlinedButton(
            key: const ValueKey('move-nudge-connect'),
            onPressed: () => _call('connect'),
            child: const Text('Connect Google Health'),
          ),
          const SizedBox(height: 8),
          if (_running)
            FilledButton.tonal(
              key: const ValueKey('move-nudge-stop'),
              onPressed: () => _call('stop'),
              child: const Text('Stop nudges'),
            )
          else
            FilledButton(
              key: const ValueKey('move-nudge-start'),
              onPressed: () => _call('start'),
              child: const Text('Start nudges'),
            ),
          const SizedBox(height: 8),
          OutlinedButton(
            key: const ValueKey('move-nudge-test'),
            onPressed: () => _call('testNudge'),
            child: const Text('Send test nudge'),
          ),
          if (!_backgroundAllowed) ...[
            const SizedBox(height: 8),
            OutlinedButton(
              key: const ValueKey('move-nudge-background'),
              onPressed: () => _call('allowBackground'),
              child: const Text('Let it run in the background'),
            ),
          ],
          const SizedBox(height: 32),
          Text('Sitting', style: theme.textTheme.titleMedium),
          const SizedBox(height: 8),
          for (final (key, label, unit) in _settingFields)
            Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: TextField(
                key: ValueKey('move-nudge-setting-$key'),
                controller: _settings[key],
                keyboardType: TextInputType.number,
                inputFormatters: [FilteringTextInputFormatter.digitsOnly],
                decoration: InputDecoration(
                  labelText: label,
                  suffixText: unit,
                  border: const OutlineInputBorder(),
                ),
              ),
            ),
          if (_settingsMessage != null) ...[
            Text(_settingsMessage!),
            const SizedBox(height: 8),
          ],
          FilledButton(
            key: const ValueKey('move-nudge-save'),
            onPressed: _saveSettings,
            child: const Text('Save sitting settings'),
          ),
        ],
      ),
    );
  }
}
