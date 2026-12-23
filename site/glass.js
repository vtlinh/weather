// What the weather does to the window: drops that run down it, flakes that melt on it, frost, fog and lightning.

import { randomFrom } from "./skyline.js";

/** How much of what falls: drops on the glass at once, new ones and streaks or flakes behind it, by weather. */
const FALLS = {
  "light-rain": { drops: 90, size: 3.2, perSecond: 5, streaks: 40 },
  "rain": { drops: 190, size: 4.4, perSecond: 16, streaks: 120 },
  "thunderstorm": { drops: 240, size: 5, perSecond: 26, streaks: 190 },
  "snow": { flakes: 170, stuck: 46 },
};

const TURN = Math.PI * 2;

/**
 * Animates `canvas`, which lies over the blurred `scene`. Lengths are in CSS pixels. `flash` lights up when lightning
 * strikes. Returns a function that stops it.
 */
export function weatherTheGlass(canvas, scene, flash, condition, isStill) {
  const context = canvas.getContext("2d");
  const scale = canvas.width / canvas.clientWidth;
  const width = canvas.clientWidth;
  const height = canvas.clientHeight;
  const random = Math.random;
  const falls = FALLS[condition] ?? {};
  // Drops that stay where they are, drawn once and wiped away by the ones that run over them.
  const resting = document.createElement("canvas");
  resting.width = canvas.width;
  resting.height = canvas.height;
  const rest = resting.getContext("2d");
  rest.scale(scale, scale);
  context.setTransform(scale, 0, 0, scale, 0, 0);

  /** A drop is a tiny lens: it shows the sharp city behind the frosted glass, upside down. */
  function drop(on, x, y, radius, stretch = 1) {
    on.save();
    on.translate(x, y);
    on.beginPath();
    on.ellipse(0, 0, radius, radius * stretch, 0, 0, TURN);
    on.clip();
    const view = Math.min(radius * 26, width / 2);
    const toScene = scene.width / width;
    const left = Math.min(width - view, Math.max(0, x - view / 2));
    const top = Math.min(height - view, Math.max(0, y - view / 2));
    on.scale(1, -1);
    on.drawImage(scene, left * toScene, top * toScene, view * toScene, view * toScene,
      -radius, -radius * stretch, radius * 2, radius * 2 * stretch);
    on.scale(1, -1);
    const shade = on.createRadialGradient(0, radius * 0.35, radius * 0.2, 0, 0, radius * Math.max(1, stretch));
    shade.addColorStop(0, "rgba(255,255,255,.22)");
    shade.addColorStop(0.65, "rgba(10,20,35,.08)");
    shade.addColorStop(1, "rgba(10,20,35,.5)");
    on.fillStyle = shade;
    on.fillRect(-radius, -radius * stretch, radius * 2, radius * 2 * stretch);
    on.fillStyle = "rgba(255,255,255,.75)";
    on.beginPath();
    on.ellipse(-radius * 0.35, -radius * stretch * 0.45, radius * 0.2, radius * 0.13, -0.6, 0, TURN);
    on.fill();
    on.restore();
  }

  function restingDrop() {
    // Many tiny ones and few large ones.
    drop(rest, random() * width, random() * height, falls.size * (0.35 + 1.1 * random() ** 3), 1 + random() * 0.25);
  }

  function crystal(on, x, y, radius, alpha) {
    on.save();
    on.translate(x, y);
    on.rotate(random() * TURN);
    on.strokeStyle = `rgba(255,255,255,${alpha})`;
    on.lineWidth = Math.max(0.7, radius / 9);
    on.lineCap = "round";
    on.beginPath();
    for (let arm = 0; arm < 6; arm++) {
      on.rotate(TURN / 6);
      on.moveTo(0, 0);
      on.lineTo(0, -radius);
      for (const [at, length] of [[0.45, 0.3], [0.7, 0.2]]) {
        on.moveTo(-radius * length, -radius * (at + length * 0.6));
        on.lineTo(0, -radius * at);
        on.lineTo(radius * length, -radius * (at + length * 0.6));
      }
    }
    on.stroke();
    on.restore();
  }

  /** Ferns of ice that grow in from the edges of the window. */
  function frost() {
    const grow = randomFrom(7);
    const reach = Math.min(width, height) * 0.2;
    const branch = (x, y, angle, length, depth) => {
      const [endX, endY] = [x + Math.cos(angle) * length, y + Math.sin(angle) * length];
      rest.strokeStyle = `rgba(255,255,255,${0.12 + depth * 0.09})`;
      rest.lineWidth = 0.4 + depth * 0.35;
      rest.beginPath();
      rest.moveTo(x, y);
      rest.lineTo(endX, endY);
      rest.stroke();
      if (depth === 0) return;
      for (let at = 0.2; at < 1; at += 0.17) {
        const [fromX, fromY] = [x + (endX - x) * at, y + (endY - y) * at];
        const side = length * 0.42 * (1.15 - at);
        branch(fromX, fromY, angle + 0.95, side, depth - 1);
        branch(fromX, fromY, angle - 0.95, side, depth - 1);
      }
    };
    const edge = rest.createRadialGradient(width / 2, height / 2, Math.min(width, height) * 0.42, width / 2, height / 2,
      Math.hypot(width, height) / 2);
    edge.addColorStop(0, "rgba(235,243,252,0)");
    edge.addColorStop(1, "rgba(235,243,252,.5)");
    rest.fillStyle = edge;
    rest.fillRect(0, 0, width, height);
    const around = 2 * (width + height);
    for (let at = 0; at < around; at += 26 + grow() * 26) {
      let [x, y, inward] = [at, 0, Math.PI / 2];
      if (at > 2 * width + height) [x, y, inward] = [0, at - 2 * width - height, 0];
      else if (at > width + height) [x, y, inward] = [at - width - height, height, -Math.PI / 2];
      else if (at > width) [x, y, inward] = [width, at - width, Math.PI];
      // Thickest in the corners.
      const corner = Math.min(Math.hypot(x, y), Math.hypot(width - x, y), Math.hypot(x, height - y),
        Math.hypot(width - x, height - y));
      const length = reach * (0.35 + 0.75 * Math.exp(-corner / (reach * 1.3))) * (0.6 + grow() * 0.6);
      branch(x, y, inward + (grow() - 0.5) * 0.9, length, 2);
    }
  }

  for (let i = 0; i < (falls.drops ?? 0) * Math.sqrt((width * height) / 330000); i++) restingDrop();
  if (falls.flakes) {
    frost();
    for (let i = 0; i < falls.stuck; i++) crystal(rest, random() * width, random() * height, 4 + random() * 8, 0.35 + random() * 0.5);
  }

  const streaks = Array.from({ length: falls.streaks ?? 0 }, () => ({
    x: random() * width * 1.2, y: random() * height, length: 14 + random() * 26, speed: 700 + random() * 500, alpha: 0.05 + random() * 0.13,
  }));
  const flakes = Array.from({ length: falls.flakes ?? 0 }, () => {
    const depth = random();
    return { x: random() * width, y: random() * height, size: 0.8 + depth * 3.4, speed: 22 + depth * 60, sway: random() * TURN, alpha: 0.3 + depth * 0.55 };
  });
  const banks = condition === "fog"
    ? Array.from({ length: 7 }, (_, i) => ({ x: random() * width, y: height * (0.2 + i * 0.12), size: Math.max(width, height) * (0.35 + random() * 0.25), speed: 6 + random() * 9 }))
    : [];
  const runners = [];
  let due = 0;
  let strikesIn = 2;

  function fallBehind(seconds, now) {
    if (streaks.length) {
      context.lineWidth = 1;
      for (const streak of streaks) {
        streak.y += streak.speed * seconds;
        streak.x -= streak.speed * seconds * 0.12;
        if (streak.y > height + 40) Object.assign(streak, { y: -40, x: random() * width * 1.2 });
        context.strokeStyle = `rgba(225,236,250,${streak.alpha})`;
        context.beginPath();
        context.moveTo(streak.x, streak.y);
        context.lineTo(streak.x + streak.length * 0.12, streak.y - streak.length);
        context.stroke();
      }
    }
    for (const flake of flakes) {
      flake.y += flake.speed * seconds;
      flake.x += Math.sin(now / 1400 + flake.sway) * 14 * seconds;
      if (flake.y > height + 6) Object.assign(flake, { y: -6, x: random() * width });
      context.fillStyle = `rgba(255,255,255,${flake.alpha})`;
      context.beginPath();
      context.arc(flake.x, flake.y, flake.size, 0, TURN);
      context.fill();
    }
    for (const bank of banks) {
      bank.x += bank.speed * seconds;
      if (bank.x > width + bank.size) bank.x = -bank.size;
      const mist = context.createRadialGradient(bank.x, bank.y, 0, bank.x, bank.y, bank.size);
      mist.addColorStop(0, "rgba(232,238,244,.2)");
      mist.addColorStop(1, "rgba(232,238,244,0)");
      context.fillStyle = mist;
      context.fillRect(bank.x - bank.size, bank.y - bank.size, bank.size * 2, bank.size * 2);
    }
  }

  function runDown(seconds) {
    due += (falls.perSecond ?? 0) * seconds;
    for (; due > 1; due--) {
      if (random() < 0.8) restingDrop();
      else if (runners.length < 14) runners.push({ x: random() * width, y: random() * height * 0.6 - 20, radius: falls.size * (1 + random() * 0.7), speed: 20, wait: 0 });
    }
    for (const runner of runners) {
      runner.wait -= seconds;
      if (runner.wait > 0) continue;
      // A real drop hesitates, then rushes on.
      if (random() < seconds * 0.9) runner.wait = random() * 0.7;
      runner.speed = Math.min(runner.speed + 260 * seconds, 60 + runner.radius * 34);
      const from = runner.y;
      runner.y += runner.speed * seconds;
      runner.x += (random() - 0.5) * runner.radius * 0.25;
      rest.save();
      rest.globalCompositeOperation = "destination-out";
      rest.lineCap = "round";
      rest.lineWidth = runner.radius * 2;
      rest.beginPath();
      rest.moveTo(runner.x, from - runner.radius);
      rest.lineTo(runner.x, runner.y);
      rest.stroke();
      rest.restore();
      if (random() < seconds * 9) drop(rest, runner.x + (random() - 0.5) * runner.radius, from - runner.radius * 2, runner.radius * (0.15 + random() * 0.25));
    }
    for (let i = runners.length - 1; i >= 0; i--) if (runners[i].y > height + 30) runners.splice(i, 1);
  }

  function strike(seconds) {
    if (condition !== "thunderstorm") return;
    strikesIn -= seconds;
    if (strikesIn > 0) return;
    strikesIn = 6 + random() * 9;
    flash.style.setProperty("--strike", `${20 + random() * 60}%`);
    flash.getAnimations().forEach((animation) => animation.cancel());
    // One soft swell and an echo, never a strobe.
    flash.animate({ opacity: [0, 0.75, 0.25, 0.5, 0] }, { duration: 1100, easing: "ease-out" });
  }

  function draw(seconds, now) {
    context.clearRect(0, 0, width, height);
    fallBehind(seconds, now);
    runDown(seconds);
    context.drawImage(resting, 0, 0, width, height);
    for (const runner of runners) drop(context, runner.x, runner.y, runner.radius, 1.35);
  }

  if (isStill || !(FALLS[condition] || banks.length)) {
    draw(0, 0);
    return () => {};
  }
  let last = performance.now();
  let frame = requestAnimationFrame(function next(now) {
    const seconds = Math.min(0.05, Math.max(0, now - last) / 1000);
    last = now;
    draw(seconds, now);
    strike(seconds);
    frame = requestAnimationFrame(next);
  });
  return () => cancelAnimationFrame(frame);
}
