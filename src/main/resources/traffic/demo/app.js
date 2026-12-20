"use strict";

const byId = (id) => document.getElementById(id);
const data = JSON.parse(byId("demo-data").textContent);
const scenarioButtons = [];
const junctions = new Map();
const roads = [];
const controls = { play: byId("play"), next: byId("next"), reset: byId("reset") };
const modeLabels = { NORMAL: "Normal", DEGRADED: "Degraded", FLASHING_YELLOW: "Flashing yellow" };
const cycleLabels = { NORMAL: "Normal", SHORT: "Short", LONG: "Long" };

let scenarioIndex = 0;
let stepIndex = 0;
let selectedId = data.scenarios[0].focus;
let timer = null;

const scenario = () => data.scenarios[scenarioIndex];
const frame = () => scenario().frames[stepIndex];
const complete = () => stepIndex === scenario().events.length;
const displayTime = (iso) => iso.slice(11, 19);
const setText = (id, value) => { byId(id).textContent = value; };

function stop() {
    clearInterval(timer);
    timer = null;
}

function selectScenario(index) {
    stop();
    scenarioIndex = index;
    stepIndex = 0;
    selectedId = scenario().focus;
    render();
}

function advance() {
    if (!complete()) {
        stepIndex += 1;
    }
    if (complete()) {
        stop();
    }
    render();
}

for (const [index, item] of data.scenarios.entries()) {
    const button = document.createElement("button");
    button.type = "button";
    button.className = "scenario";
    const locus = document.createElement("span");
    locus.className = "scenario-locus";
    locus.textContent = item.focus;
    button.append(locus, item.name);
    button.addEventListener("click", () => selectScenario(index));
    byId("scenarios").append(button);
    scenarioButtons.push(button);
}

const positions = new Map();
const zones = [...new Set(frame().intersections.map(({ zone }) => zone))];
for (const [row, zone] of zones.entries()) {
    const nodes = frame().intersections.filter((intersection) => intersection.zone === zone);
    for (const [column, intersection] of nodes.entries()) {
        const { id } = intersection;
        const position = { x: 22 + column * 28, y: 33 + row * 38 };
        positions.set(id, position);
        const button = document.createElement("button");
        button.type = "button";
        button.className = "junction";
        button.style.left = `${position.x}%`;
        button.style.top = `${position.y}%`;
        const caption = document.createElement("span");
        caption.className = "junction-data";
        caption.setAttribute("aria-hidden", "true");
        button.append(id, caption);
        button.addEventListener("click", () => {
            selectedId = id;
            render();
        });
        byId("intersections").append(button);
        junctions.set(id, { button, caption });
    }
}

for (const [from, to] of data.roads) {
    const start = positions.get(from);
    const end = positions.get(to);
    const horizontal = start.y === end.y;
    const road = document.createElement("div");
    road.className = `road ${horizontal ? "horizontal" : "vertical"}`;
    road.style.left = `${Math.min(start.x, end.x)}%`;
    road.style.top = `${Math.min(start.y, end.y)}%`;
    if (horizontal) {
        road.style.width = `${Math.abs(start.x - end.x)}%`;
    } else {
        road.style.height = `${Math.abs(start.y - end.y)}%`;
    }
    byId("roads").append(road);
    roads.push({ from, to, road });
}

function renderMap(current) {
    const previousCount = scenario().frames[stepIndex - 1]?.journal.length ?? 0;
    const affected = new Set(current.journal.slice(previousCount)
        .filter((entry) => entry.effective)
        .flatMap((entry) => entry.intersections));
    const { route } = current;

    for (const intersection of current.intersections) {
        const { id, reading, mode } = intersection;
        const { button, caption } = junctions.get(id);
        const status = reading.accident ? "Accident" : modeLabels[mode];
        button.setAttribute("aria-pressed", String(id === selectedId));
        button.setAttribute("aria-label", `Intersection ${id}, ${status}`);
        button.classList.toggle("blocked", Boolean(reading.accident));
        button.classList.toggle("degraded", mode !== "NORMAL");
        button.classList.toggle("affected", affected.has(id));
        button.classList.toggle("on-route", route.includes(id));
        caption.textContent = reading.accident ? "Blocked" : mode !== "NORMAL" ? status
            : reading.queue === undefined ? "No reading" : `${reading.queue} cars`;
    }

    for (const { from, to, road } of roads) {
        const start = route.indexOf(from);
        const end = route.indexOf(to);
        road.classList.toggle("detour", start >= 0 && end >= 0 && Math.abs(start - end) === 1);
    }

    byId("detour").hidden = route.length === 0;
    setText("detour", `Suggested detour · ${route.join(" → ")}`);
}

function renderDetails(intersection) {
    const { id, zone, mode, green, silence, cycle, walkPhases, reading } = intersection;
    const hasReading = reading.queue !== undefined;
    const flags = [
        reading.emergency && "Emergency",
        reading.accident && "Accident",
        reading.pedestrian && "Pedestrian",
    ].filter(Boolean);

    setText("detail-id", id);
    setText("detail-zone", `${zone.replace("Zone", "Zone ")} · ${hasReading ? "Latest telemetry" : "No sensor reading yet"}`);
    setText("detail-mode", modeLabels[mode]);
    byId("detail-mode").classList.toggle("warning", mode !== "NORMAL");
    byId("detail-mode").classList.toggle("accident", Boolean(reading.accident));
    setText("detail-queue", hasReading ? `${reading.queue} cars` : "—");
    setText("detail-speed", hasReading ? `${reading.speed} km/h` : "—");
    setText("detail-green", `${green} s`);
    setText("detail-silence", `${silence} s`);
    setText("detail-cycle", cycleLabels[cycle]);
    setText("detail-walk", walkPhases);
    setText("detail-flags", hasReading ? flags.join(", ") || "None reported" : "—");
}

function renderJournal(entries) {
    const count = entries.length;
    setText("journal-count", `${count} logged ${count === 1 ? "action" : "actions"}`);
    byId("empty-journal").hidden = count > 0;
    byId("journal-scroll").hidden = count === 0;
    setText("empty-journal", stepIndex === 0 ? "Start playback or step through events to see which rules fire."
        : "No rules have fired yet.");
    const rows = entries.map((entry) => {
        const row = document.createElement("tr");
        const outcome = entry.effective ? entry.outcome : `${entry.outcome} (no change)`;
        for (const value of [displayTime(entry.time), entry.rule, entry.command, outcome]) {
            const cell = row.insertCell();
            cell.textContent = value;
        }
        return row;
    });
    byId("journal").replaceChildren(...rows);
}

function describeEvent(event) {
    return `${displayTime(event.time)} · ${event.trigger} · ${event.detail}`;
}

function render() {
    const current = frame();
    const active = scenario();
    const next = active.events[stepIndex];
    const previous = active.events[stepIndex - 1];

    scenarioButtons.forEach((button, index) => button.setAttribute("aria-pressed", String(index === scenarioIndex)));
    byId("clock").dateTime = current.time;
    setText("clock", displayTime(current.time));
    setText("scenario-description", active.description);
    setText("progress", `${stepIndex} of ${active.events.length} events${complete() ? " · Complete" : ""}`);
    setText("last-event", previous ? describeEvent(previous) : "No events processed");
    setText("next-event", next ? describeEvent(next) : "Scenario complete");
    controls.next.disabled = complete() || timer !== null;
    controls.play.textContent = timer !== null ? "Pause" : complete() ? "Replay" : "Play";

    renderMap(current);
    renderDetails(current.intersections.find(({ id }) => id === selectedId));
    renderJournal(current.journal);
}

controls.next.addEventListener("click", advance);
controls.reset.addEventListener("click", () => selectScenario(scenarioIndex));
controls.play.addEventListener("click", () => {
    if (timer !== null) {
        stop();
    } else {
        if (complete()) {
            stepIndex = 0;
        }
        timer = setInterval(advance, 1100);
    }
    render();
});

render();
