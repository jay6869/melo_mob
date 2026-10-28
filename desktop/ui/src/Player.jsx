import React, { useEffect, useRef, useState } from "react";
import {
  PlayIcon,
  PauseIcon,
  SkipBackIcon,
  SkipForwardIcon,
  ShuffleIcon,
  RepeatIcon,
  RepeatOnceIcon,
  SpeakerHighIcon,
  QueueIcon,
  MicrophoneStageIcon,
  ArrowsOutSimpleIcon,
  TimerIcon,
  ArrowClockwiseIcon,
} from "@phosphor-icons/react";
const api = window.melo;
export const time = (value) => {
  const s = Math.max(0, Math.floor(value || 0));
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`;
};
export function Cover({ track, className = "", onClick }) {
  return (
    <div className={"cover " + className} onClick={onClick}>
      <span>{(track?.title || "m").slice(0, 1).toUpperCase()}</span>
      {track?.artwork && (
        <img
          src={track.artwork}
          alt=""
          onError={(event) => {
            event.currentTarget.style.display = "none";
          }}
        />
      )}
    </div>
  );
}
export function IconButton({
  label,
  children,
  onClick,
  active,
  disabled,
  className = "",
}) {
  return (
    <button
      title={label}
      aria-label={label}
      disabled={disabled}
      onClick={onClick}
      className={"icon-button " + (active ? "active " : "") + className}
    >
      {children}
    </button>
  );
}
export default function Player({
  state,
  onLyrics,
  onQueue,
  onSleeve,
  sleeveOpen,
  notice,
}) {
  const settings = state.settings,
    id = state.queue.ids[state.queue.index],
    track = state.tracks[id],
    nextId = state.queue.ids[state.queue.index + 1];
  const decks = useRef(null),
    active = useRef(0),
    graph = useRef(null),
    generation = useRef(0),
    fading = useRef(null),
    prepared = useRef(null),
    currentId = useRef(id),
    wanted = useRef(state.playing),
    latest = useRef(state),
    checkpoint = useRef({ id: null, ms: 0, started: false, total: 0 });
  const [progress, setProgress] = useState({
      position: state.queue.position || 0,
      duration: track?.seconds || 0,
      loading: false,
      error: "",
      quality: "",
    }),
    [sleepUntil, setSleepUntil] = useState(0),
    [sleepMenu, setSleepMenu] = useState(false);
  const sleepRef = useRef(0),
    endAfter = useRef(false),
    lastSample = useRef({ wall: performance.now(), position: 0 }),
    retry = useRef(0);
  latest.current = state;
  wanted.current = state.playing;
  currentId.current = id;
  sleepRef.current = sleepUntil;
  function flush() {
    const c = checkpoint.current;
    if (c.id && c.ms > 0) {
      api.call("record", { id: c.id, ms: c.ms }).catch(() => {});
      c.ms = 0;
    }
  }
  async function ensureGraph() {
    if (graph.current) return graph.current;
    const context = new AudioContext();
    const gains = decks.current.map((audio) => {
      const source = context.createMediaElementSource(audio),
        gain = context.createGain();
      source.connect(gain);
      return gain;
    });
    const filters = [60, 230, 910, 3600, 14000].map((frequency) => {
      const node = context.createBiquadFilter();
      node.type = "peaking";
      node.frequency.value = frequency;
      node.Q.value = 1;
      return node;
    });
    const bass = context.createBiquadFilter();
    bass.type = "lowshelf";
    bass.frequency.value = 110;
    const analyser = context.createAnalyser();
    analyser.fftSize = 1024;
    const master = context.createGain(),
      limiter = context.createDynamicsCompressor();
    limiter.threshold.value = -3;
    limiter.ratio.value = 12;
    gains.forEach((gain) => gain.connect(filters[0]));
    filters.forEach((filter, index) =>
      filter.connect(filters[index + 1] || bass),
    );
    bass.connect(analyser);
    analyser.connect(master);
    master.connect(limiter);
    limiter.connect(context.destination);
    gains[0].gain.value = 1;
    gains[1].gain.value = 0;
    graph.current = {
      context,
      gains,
      filters,
      bass,
      master,
      analyser,
      normal: 1,
    };
    applySettings();
    return graph.current;
  }
  function applySettings() {
    const s = latest.current.settings,
      g = graph.current;
    if (decks.current)
      decks.current.forEach((audio) => {
        audio.playbackRate = s.speed;
        audio.preservesPitch = true;
        if (!g) audio.volume = s.volume;
      });
    if (g) {
      g.filters.forEach((filter, index) =>
        filter.gain.setTargetAtTime(s.eq[index], g.context.currentTime, 0.08),
      );
      g.bass.gain.setTargetAtTime(s.bass, g.context.currentTime, 0.08);
      g.master.gain.setTargetAtTime(
        s.volume * (s.normalize ? g.normal : 1),
        g.context.currentTime,
        0.1,
      );
    }
  }
  function cancelFade() {
    const g = graph.current;
    if (!g || !decks.current) return;
    fading.current = null;
    prepared.current = null;
    decks.current[1 - active.current].pause();
    g.gains.forEach((gain, index) => {
      gain.gain.cancelScheduledValues(g.context.currentTime);
      gain.gain.setValueAtTime(
        index === active.current ? 1 : 0,
        g.context.currentTime,
      );
    });
  }
  async function load(sourceId, fresh = false) {
    if (!sourceId || !decks.current) return;
    const token = ++generation.current;
    setProgress((p) => ({ ...p, loading: true, error: "" }));
    try {
      const source = await api.call("prepare", { id: sourceId, fresh });
      if (token !== generation.current) return;
      const audio = decks.current[active.current];
      audio.src = source.url;
      audio.load();
      audio.onloadedmetadata = () => {
        if (token !== generation.current) return;
        const pos = latest.current.queue.position || 0;
        if (pos > 0 && pos < audio.duration) audio.currentTime = pos;
        setProgress((p) => ({
          ...p,
          duration: Number.isFinite(audio.duration)
            ? audio.duration
            : source.seconds,
          quality: source.quality,
          loading: false,
        }));
      };
      if (wanted.current) {
        const g = await ensureGraph();
        await g.context.resume();
        applySettings();
        await audio.play();
      }
    } catch (error) {
      if (token !== generation.current) return;
      setProgress((p) => ({ ...p, error: error.message, loading: false }));
      api.call("queue", { op: "pause" }).catch(() => {});
    }
  }
  useEffect(() => {
    decks.current = [new Audio(), new Audio()];
    decks.current.forEach((audio) => {
      audio.preload = "auto";
      audio.crossOrigin = "anonymous";
      audio.addEventListener("playing", () => {
        const c = checkpoint.current;
        if (audio !== decks.current[active.current] || !currentId.current)
          return;
        if (!c.started) {
          c.id = currentId.current;
          c.started = true;
          api
            .call("record", { id: c.id, ms: 0, started: true })
            .catch(() => {});
        }
        setProgress((p) => ({ ...p, loading: false }));
      });
      audio.addEventListener("ended", () => {
        if (audio !== decks.current[active.current]) return;
        flush();
        if (endAfter.current) {
          endAfter.current = false;
          api.call("queue", { op: "pause" }).catch(() => {});
        } else api.call("queue", { op: "next", natural: true }).catch(notice);
      });
      audio.addEventListener("error", () => {
        if (audio !== decks.current[active.current] || !currentId.current)
          return;
        if (retry.current++ === 0) load(currentId.current, true);
        else {
          setProgress((p) => ({
            ...p,
            error:
              "This recording could not play. Retry or choose another version.",
            loading: false,
          }));
          api.call("queue", { op: "pause" }).catch(() => {});
        }
      });
    });
    const seek = (event) => {
      const audio = decks.current[active.current];
      if (!audio || !Number.isFinite(audio.duration)) return;
      const value =
        event.detail?.absolute ??
        audio.currentTime + (event.detail?.delta || 0);
      cancelFade();
      audio.currentTime = Math.max(0, Math.min(audio.duration, value));
    };
    window.addEventListener("melo:seek", seek);
    const off = api.on("command", (command) => {
      if (command === "restart") {
        flush();
        checkpoint.current = {
          id: currentId.current,
          ms: 0,
          started: false,
          total: 0,
        };
        decks.current[active.current].currentTime = 0;
        decks.current[active.current].play().catch(() => {});
      }
    });
    const interval = setInterval(() => {
      const audio = decks.current?.[active.current];
      if (!audio) return;
      const now = performance.now(),
        delta = (now - lastSample.current.wall) / 1000,
        move = audio.currentTime - lastSample.current.position;
      lastSample.current = { wall: now, position: audio.currentTime };
      const c = checkpoint.current;
      if (
        !audio.paused &&
        audio.readyState >= 3 &&
        move > 0 &&
        move <= delta * audio.playbackRate + 0.65
      ) {
        const ms = Math.min(delta, move / audio.playbackRate) * 1000;
        c.ms += ms;
        c.total += ms;
        if (c.ms >= 10000) flush();
      }
      const duration = Number.isFinite(audio.duration)
        ? audio.duration
        : latest.current.tracks[currentId.current]?.seconds || 0;
      setProgress((p) => ({
        ...p,
        position: audio.currentTime || 0,
        duration,
      }));
      window.dispatchEvent(
        new CustomEvent("melo:progress", { detail: audio.currentTime || 0 }),
      );
      if (!audio.paused && graph.current) {
        const g = graph.current,
          s = latest.current.settings;
        if (s.normalize) {
          const samples = new Float32Array(g.analyser.fftSize);
          g.analyser.getFloatTimeDomainData(samples);
          const rms = Math.sqrt(
            samples.reduce((n, x) => n + x * x, 0) / samples.length,
          );
          if (rms > 0.005) {
            const target = Math.max(0.55, Math.min(1.8, 0.16 / rms));
            g.normal = g.normal * 0.96 + target * 0.04;
            g.master.gain.setTargetAtTime(
              s.volume * g.normal,
              g.context.currentTime,
              0.25,
            );
          }
        }
        if (sleepRef.current) {
          const left = (sleepRef.current - Date.now()) / 1000;
          if (left <= 0) {
            api.call("queue", { op: "pause" }).catch(() => {});
            setSleepUntil(0);
          } else if (left < 5)
            g.master.gain.setTargetAtTime(
              (s.volume * left) / 5,
              g.context.currentTime,
              0.2,
            );
        }
        const next = latest.current.queue.ids[latest.current.queue.index + 1],
          fade = s.crossfade;
        if (
          fade > 0 &&
          s.repeat !== "one" &&
          next &&
          duration > 0 &&
          duration - audio.currentTime <= fade + 6 &&
          !prepared.current
        ) {
          prepared.current = next;
          const token = generation.current;
          api
            .call("prepare", { id: next })
            .then((source) => {
              if (token !== generation.current || prepared.current !== next)
                return;
              const b = decks.current[1 - active.current];
              b.src = source.url;
              b.load();
            })
            .catch(() => {
              prepared.current = null;
            });
        }
        const b = decks.current[1 - active.current];
        if (
          fade > 0 &&
          duration > 0 &&
          duration - audio.currentTime <= fade &&
          prepared.current === next &&
          b.readyState >= 3 &&
          !fading.current
        ) {
          fading.current = { id: next, deck: 1 - active.current };
          g.gains[active.current].gain.setValueAtTime(1, g.context.currentTime);
          g.gains[active.current].gain.linearRampToValueAtTime(
            0,
            g.context.currentTime + Math.max(0.1, duration - audio.currentTime),
          );
          g.gains[1 - active.current].gain.setValueAtTime(
            0,
            g.context.currentTime,
          );
          g.gains[1 - active.current].gain.linearRampToValueAtTime(
            1,
            g.context.currentTime + Math.max(0.1, duration - audio.currentTime),
          );
          b.playbackRate = s.speed;
          b.play().catch(() => {
            fading.current = null;
          });
        }
      }
      if (Math.floor(now / 1000) % 5 === 0 && currentId.current)
        api
          .call("position", { seconds: audio.currentTime || 0 })
          .catch(() => {});
    }, 250);
    return () => {
      flush();
      generation.current++;
      clearInterval(interval);
      window.removeEventListener("melo:seek", seek);
      off();
      decks.current.forEach((a) => {
        a.pause();
        a.removeAttribute("src");
        a.load();
      });
      graph.current?.context.close();
    };
  }, []);
  useEffect(() => {
    flush();
    retry.current = 0;
    checkpoint.current = { id, ms: 0, started: false, total: 0 };
    lastSample.current = { wall: performance.now(), position: 0 };
    if (!id) {
      decks.current?.forEach((a) => a.pause());
      return;
    }
    if (fading.current?.id === id) {
      const old = active.current;
      active.current = fading.current.deck;
      decks.current[old].pause();
      fading.current = null;
      prepared.current = null;
      checkpoint.current.started = true;
      api.call("record", { id, ms: 0, started: true }).catch(() => {});
      setProgress((p) => ({ ...p, error: "", loading: false }));
      return;
    }
    cancelFade();
    decks.current?.forEach((a) => {
      a.pause();
      a.removeAttribute("src");
      a.load();
    });
    setProgress({
      position: state.queue.position || 0,
      duration: track?.seconds || 0,
      loading: false,
      error: "",
      quality: "",
    });
  }, [id]);
  useEffect(() => {
    if (!decks.current || !id) return;
    const a = decks.current[active.current];
    if (state.playing) {
      if (!a.getAttribute("src")) load(id);
      else
        ensureGraph()
          .then((g) => g.context.resume())
          .then(() => a.play())
          .catch((error) => {
            setProgress((p) => ({ ...p, error: error.message }));
          });
    } else {
      cancelFade();
      a.pause();
      flush();
      applySettings();
    }
  }, [state.playing, id]);
  useEffect(() => {
    applySettings();
  }, [settings]);
  useEffect(() => {
    if (!("mediaSession" in navigator)) return;
    navigator.mediaSession.metadata = track
      ? new MediaMetadata({
          title: track.title,
          artist: track.artist,
          album: track.album || "",
          artwork: track.artwork?.startsWith("https://")
            ? [{ src: track.artwork }]
            : [],
        })
      : null;
    navigator.mediaSession.playbackState = state.playing ? "playing" : "paused";
  }, [id, state.playing]);
  useEffect(() => {
    if (!("mediaSession" in navigator)) return;
    const actions = {
      play: () => {
        if (!wanted.current) api.call("queue", { op: "toggle" });
      },
      pause: () => api.call("queue", { op: "pause" }),
      nexttrack: () => api.call("queue", { op: "next" }),
      previoustrack: () => api.call("queue", { op: "previous" }),
      seekbackward: (e) =>
        window.dispatchEvent(
          new CustomEvent("melo:seek", {
            detail: { delta: -(e.seekOffset || 5) },
          }),
        ),
      seekforward: (e) =>
        window.dispatchEvent(
          new CustomEvent("melo:seek", {
            detail: { delta: e.seekOffset || 5 },
          }),
        ),
      seekto: (e) =>
        window.dispatchEvent(
          new CustomEvent("melo:seek", { detail: { absolute: e.seekTime } }),
        ),
    };
    for (const [name, handler] of Object.entries(actions))
      try {
        navigator.mediaSession.setActionHandler(name, handler);
      } catch {}
    return () => {
      for (const name of Object.keys(actions))
        try {
          navigator.mediaSession.setActionHandler(name, null);
        } catch {}
    };
  }, []);
  const toggle = () => api.call("queue", { op: "toggle" }).catch(notice);
  return (
    <footer className="player" aria-label="Playback controls">
      <div className="player-track">
        <button
          className={"sleeve-open " + (sleeveOpen ? "" : "sleeve-origin")}
          aria-label="Open playing sleeve"
          onClick={onSleeve}
          disabled={!track}
        >
          <Cover track={track} />
        </button>
        <div>
          <strong>{track?.title || "Nothing playing yet"}</strong>
          <span>
            {progress.error ? (
              <button
                className="text-link error"
                onClick={() => {
                  retry.current = 0;
                  load(id, true);
                  api.call("queue", { op: "toggle" });
                }}
              >
                Retry playback
              </button>
            ) : progress.loading ? (
              "Preparing audio…"
            ) : (
              track?.artist || "Find a song or import your music"
            )}
          </span>
        </div>
        {(track || state.mini) && (
          <IconButton
            label={state.mini ? "Expand player" : "Mini-player"}
            onClick={() => api.call("mini")}
          >
            <ArrowsOutSimpleIcon />
          </IconButton>
        )}
      </div>
      <div className="transport">
        <div className="transport-buttons">
          <IconButton
            label="Shuffle"
            active={settings.shuffle}
            onClick={() => api.call("settings", { shuffle: !settings.shuffle })}
          >
            <ShuffleIcon />
          </IconButton>
          <IconButton
            label="Previous song"
            disabled={!track}
            onClick={() => api.call("queue", { op: "previous" })}
          >
            <SkipBackIcon weight="fill" />
          </IconButton>
          <button
            className="play-button"
            aria-label={state.playing ? "Pause" : "Play"}
            title={(state.playing ? "Pause" : "Play") + " (Space)"}
            disabled={!track}
            onClick={toggle}
          >
            <span
              aria-hidden="true"
              className={
                "transport-morph " + (state.playing ? "is-playing" : "")
              }
            >
              <i />
              <i />
            </span>
          </button>
          <IconButton
            label="Next song (Alt →)"
            disabled={!track}
            onClick={() => api.call("queue", { op: "next" })}
          >
            <SkipForwardIcon weight="fill" />
          </IconButton>
          <IconButton
            label={"Repeat: " + settings.repeat}
            active={settings.repeat !== "off"}
            onClick={() =>
              api.call("settings", {
                repeat: { off: "all", all: "one", one: "off" }[settings.repeat],
              })
            }
          >
            {settings.repeat === "one" ? <RepeatOnceIcon /> : <RepeatIcon />}
          </IconButton>
        </div>
        <div className="seek">
          <time>{time(progress.position)}</time>
          <input
            type="range"
            aria-label="Song position"
            min="0"
            max={progress.duration || 1}
            step=".1"
            value={Math.min(progress.position, progress.duration || 1)}
            disabled={!track}
            onChange={(e) =>
              window.dispatchEvent(
                new CustomEvent("melo:seek", {
                  detail: { absolute: Number(e.target.value) },
                }),
              )
            }
          />
          <time>{time(progress.duration)}</time>
        </div>
      </div>
      <div className="player-tools">
        <small className="quality">{progress.quality}</small>
        <IconButton label="Lyrics" disabled={!track} onClick={onLyrics}>
          <MicrophoneStageIcon />
        </IconButton>
        <div className="sleep-wrap">
          <IconButton
            label="Sleep timer"
            active={!!sleepUntil || endAfter.current}
            onClick={() => setSleepMenu(!sleepMenu)}
          >
            <TimerIcon />
          </IconButton>
          {sleepMenu && (
            <div className="popover sleep-menu">
              {[15, 30, 60].map((n) => (
                <button
                  key={n}
                  onClick={() => {
                    setSleepUntil(Date.now() + n * 60000);
                    endAfter.current = false;
                    setSleepMenu(false);
                  }}
                >
                  {n} minutes
                </button>
              ))}
              <button
                onClick={() => {
                  endAfter.current = true;
                  setSleepUntil(0);
                  setSleepMenu(false);
                }}
              >
                After this song
              </button>
              <button
                onClick={() => {
                  endAfter.current = false;
                  setSleepUntil(0);
                  setSleepMenu(false);
                }}
              >
                Turn timer off
              </button>
            </div>
          )}
        </div>
        <IconButton label="Queue" onClick={onQueue}>
          <QueueIcon />
        </IconButton>
        <SpeakerHighIcon />
        <input
          aria-label="Volume"
          type="range"
          min="0"
          max="1"
          step=".01"
          value={settings.volume}
          onChange={(e) =>
            api.call("settings", { volume: Number(e.target.value) })
          }
        />
      </div>
    </footer>
  );
}
