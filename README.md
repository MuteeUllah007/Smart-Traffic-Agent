# SmartTraffic Agent

SmartTraffic Agent applies editable traffic policies to a simulated road network.

## Browser demo

From the repo root, with Java 17 or newer and Maven installed, run:

```bash
mvn compile exec:exec
```

Open `target/traffic-demo.html` in your browser. The file works offline and can be shared on its own. Regenerate it after editing `rules/traffic.rules`.

- **Heavy queue** feeds three readings into `onReading()`. Step through them to watch A1's green time change from 30 to 45 seconds.
- **Accident detour** reports an accident at B1. The map shows the advisory route, and the journal shows the advisory and alert.
- **Silent sensor** calls `onTick()` at 30 and 31 seconds after B2's last reading. The second tick marks B2 as degraded.

Select an intersection to inspect its latest reading and signal state. Use **Next event** for a walkthrough or **Play** for automatic playback. **Reset** returns the selected scenario to its initial state.

The Java engine runs each scenario while generating the demo file. The browser plays back the resulting grid snapshots and journal entries.
