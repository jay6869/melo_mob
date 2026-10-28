import React, { useEffect, useRef, useState } from "react";
import {
  PlayIcon,
  HeartIcon,
  ArrowUpRightIcon,
  FolderOpenIcon,
  MagnifyingGlassIcon,
} from "@phosphor-icons/react";
import { Cover } from "./Player";

/** Displayed artwork is reused as light; the opaque ink layer keeps text readable. */
export function SleeveLight({ track, playing }) {
  const canvas = useRef();
  useEffect(() => {
    const draw = () => {
      const loaded = [...document.images].find(
        (image) =>
          image.complete &&
          image.naturalWidth &&
          (image.src === track?.artwork || image.currentSrc === track?.artwork),
      );
      const context = canvas.current?.getContext("2d");
      context?.clearRect(0, 0, 96, 96);
      if (loaded) context?.drawImage(loaded, 0, 0, 96, 96);
    };
    draw();
    document.addEventListener("load", draw, true);
    return () => document.removeEventListener("load", draw, true);
  }, [track?.artwork]);
  return (
    <div
      className={"sleeve-light " + (playing ? "drifting" : "resting")}
      aria-hidden="true"
    >
      <canvas ref={canvas} width="96" height="96" />
      <div className="sleeve-grain" />
    </div>
  );
}

export function Poster({ title, note, tone = "sage", children }) {
  return (
    <div className={"liner-poster tone-" + tone}>
      <span className="eyebrow">{note}</span>
      <span className="poster-rings" aria-hidden="true" />
      <strong>{title}</strong>
      {children}
    </div>
  );
}

export function ListenPage({
  state,
  current,
  play,
  resume,
  search,
  importMusic,
  navigate,
  table,
  startMood,
  busy,
}) {
  const [picks, setPicks] = useState([]),
    [artistMode, setArtistMode] = useState(false);
  const hour = new Date().getHours();
  const [greeting, context] =
    hour < 12
      ? ["Morning", "a gentle beginning"]
      : hour < 17
        ? ["Afternoon", "find your rhythm"]
        : hour < 21
          ? ["Evening", "slow and warm"]
          : ["Late night", "a little closer"];
  const history = state.history.map((id) => state.tracks[id]).filter(Boolean);
  const favourites = state.liked.map((id) => state.tracks[id]).filter(Boolean);
  const best = current || history[0] || favourites[0];
  const choices = artistMode
    ? [
        "Sade",
        "Nujabes",
        "A. R. Rahman",
        "Radiohead",
        "Yohani",
        "Billie Eilish",
      ]
    : [
        "Slow & warm",
        "After hours",
        "A little energy",
        "Deep focus",
        "Indie favourites",
        "Sinhala favourites",
      ];
  const queries = [
    "mellow soul music",
    "late night jazz music",
    "upbeat pop music",
    "instrumental focus music",
    "indie music",
    "Sinhala songs",
  ];
  return (
    <>
      <div className="listen-date eyebrow">
        {new Date().toLocaleDateString(undefined, {
          weekday: "long",
          day: "numeric",
          month: "long",
        })}{" "}
        / your listening room
      </div>
      <header className="editorial-greeting">
        <h1>
          {greeting}
          <span>
            — <em>{context}</em>
          </span>
        </h1>
        <span className="issue-mark" aria-hidden="true">
          m.
        </span>
      </header>
      {best ? (
        <button
          className="best-play"
          onClick={() =>
            current
              ? resume()
              : play(best, history.length ? history : favourites)
          }
        >
          <div>
            <span className="eyebrow">
              {current ? "Pick up where you left off" : "A good place to begin"}
            </span>
            <h2>{best.title}</h2>
            <p>{best.artist}</p>
            <span className="play-caption">
              <PlayIcon weight="fill" />{" "}
              {current && state.playing ? "Pause" : "Play now"}
            </span>
          </div>
          <Cover track={best} />
        </button>
      ) : null}
      {(!best || (picks.length > 0 && picks.length < 3)) && (
        <section className="first-listen">
          <div>
            <span className="eyebrow">Side A / the first five minutes</span>
            <h2>
              Start
              <br />
              <em>somewhere good.</em>
            </h2>
            <p>Pick up to three. The first tap starts the music.</p>
            <div className="segmented" aria-label="Starting points">
              <button
                aria-pressed={!artistMode}
                onClick={() => setArtistMode(false)}
              >
                Moods
              </button>
              <button
                aria-pressed={artistMode}
                onClick={() => setArtistMode(true)}
              >
                Artists
              </button>
            </div>
            <div className="mood-picks">
              {choices.map((choice, i) => (
                <button
                  key={choice}
                  aria-pressed={picks.includes(choice)}
                  disabled={
                    busy || (!picks.includes(choice) && picks.length >= 3)
                  }
                  onClick={async () => {
                    if (picks.includes(choice)) return;
                    const succeeded = await startMood(
                      artistMode ? choice : queries[i],
                    );
                    if (succeeded) setPicks((old) => [...old, choice]);
                  }}
                >
                  {choice}
                  <ArrowUpRightIcon />
                </button>
              ))}
            </div>
            <span className="eyebrow" role="status">
              {busy
                ? "Finding your starting point…"
                : "Your taste stays on this computer"}
            </span>
          </div>
          <Poster
            title={
              <>
                a little
                <br />
                <em>closer.</em>
              </>
            }
            note="Melo / Liner Notes"
            tone="butter"
          >
            <span className="poster-side">33⅓ / PLAY SOMETHING YOU LOVE</span>
          </Poster>
        </section>
      )}
      {(favourites.length > 0 || state.playlists.length > 0) && (
        <>
          <div className="section-heading">
            <h2>Kept close</h2>
            <button className="text-link" onClick={() => navigate("library")}>
              Your library <ArrowUpRightIcon />
            </button>
          </div>
          <div className="collection-sleeves">
            {favourites.length > 0 && (
              <button onClick={() => navigate("liked")}>
                <Poster
                  title="Liked songs"
                  note={`${favourites.length} songs / chosen by you`}
                  tone="rose"
                />
                <small>Your favourites, together.</small>
              </button>
            )}
            {state.playlists.slice(0, 4).map((list, i) => (
              <button
                key={list.id}
                onClick={() => navigate("playlist", { id: list.id })}
              >
                <Poster
                  title={list.name}
                  note={`${list.ids.length} songs / your playlist`}
                  tone={i % 2 ? "lilac" : "sage"}
                />
                <small>Collected by you.</small>
              </button>
            ))}
          </div>
        </>
      )}
      {history.length > 0 && (
        <>
          <div className="section-heading">
            <h2>Jump back in</h2>
            <button className="text-link" onClick={() => navigate("insights")}>
              Your listening <ArrowUpRightIcon />
            </button>
          </div>
          {table(history.slice(0, 6), { compact: true })}
        </>
      )}
      <div className="section-heading">
        <h2>A different pace</h2>
        <button className="text-link" onClick={importMusic}>
          <FolderOpenIcon /> Import music
        </button>
      </div>
      <div className="browse-sleeves">
        {["Jazz", "Indie folk", "Ambient", "Soul", "Electronic"].map(
          (text, i) => (
            <button key={text} onClick={() => search(text, "music_songs")}>
              <Poster
                title={text}
                note={`0${i + 1} / browse`}
                tone={["butter", "sage", "lilac", "rose", "peach"][i]}
              />
            </button>
          ),
        )}
      </div>
    </>
  );
}

export function SearchWelcome({ recent, search }) {
  return (
    <div className="search-welcome">
      {recent?.length > 0 && (
        <>
          <span className="eyebrow">Recently searched</span>
          <div className="recent-chips">
            {recent.slice(0, 8).map((text) => (
              <button key={text} onClick={() => search(text)}>
                <MagnifyingGlassIcon />
                {text}
              </button>
            ))}
          </div>
        </>
      )}
      <div className="section-heading">
        <h2>Follow a feeling</h2>
      </div>
      <div className="browse-sleeves">
        {[
          "Jazz",
          "Indie folk",
          "Ambient",
          "Soul",
          "Electronic",
          "Sinhala songs",
        ].map((text, i) => (
          <button key={text} onClick={() => search(text, "music_songs")}>
            <Poster
              title={text}
              note="Browse the catalogue"
              tone={["butter", "sage", "lilac", "rose", "peach", "sage"][i]}
            />
          </button>
        ))}
      </div>
    </div>
  );
}

export function NowPlayingPanel({
  state,
  track,
  openArtist,
  like,
  onLyrics,
  context,
}) {
  if (!track)
    return (
      <div className="now-empty">
        <Poster
          title={
            <>
              Your next
              <br />
              <em>favourite.</em>
            </>
          }
          note="A sleeve for every song"
          tone="lilac"
        />
        <p>Find a song. Make yourself at home.</p>
      </div>
    );
  return (
    <section className="now-sleeve">
      <SleeveLight track={track} playing={state.playing} />
      <span className="eyebrow">From {context || "your queue"}</span>
      <Cover track={track} className="now-art" />
      <h2>{track.title}</h2>
      <button className="artist-link" onClick={() => openArtist(track)}>
        {track.artist}
      </button>
      <span className="eyebrow">
        {track.local ? "On this computer" : "YouTube Music"}
      </span>
      <div className="button-row">
        <button className="secondary" onClick={onLyrics}>
          Read along
        </button>
        <button
          className="icon-button"
          title={state.liked.includes(track.id) ? "Unlike song" : "Like song"}
          aria-label={
            state.liked.includes(track.id) ? "Unlike song" : "Like song"
          }
          onClick={() => like(track.id)}
        >
          <HeartIcon
            weight={state.liked.includes(track.id) ? "fill" : "regular"}
          />
        </button>
      </div>
    </section>
  );
}

/** Pointer changes preview locally; the existing settings API receives one commit on release. */
export function EqualizerCurve({ values, change }) {
  const [draft, setDraft] = useState(null),
    bands = draft || values;
  const point = (i, value) => `${8 + i * 21},${44 - value * 2.5}`;
  return (
    <svg
      className="eq-curve"
      viewBox="0 0 100 88"
      aria-label="Equalizer curve; use the labelled band sliders for precise adjustment"
      role="img"
      onPointerDown={(e) => {
        e.currentTarget.setPointerCapture(e.pointerId);
        setDraft([...values]);
      }}
      onPointerMove={(e) => {
        if (!e.currentTarget.hasPointerCapture(e.pointerId)) return;
        const box = e.currentTarget.getBoundingClientRect();
        const i = Math.max(
          0,
          Math.min(
            4,
            Math.round((((e.clientX - box.left) / box.width) * 100 - 8) / 21),
          ),
        );
        const gain = Math.max(
          -12,
          Math.min(
            12,
            Math.round((44 - ((e.clientY - box.top) / box.height) * 88) / 2.5),
          ),
        );
        setDraft((old) =>
          (old || values).map((v, at) => (at === i ? gain : v)),
        );
      }}
      onPointerUp={(e) => {
        if (draft) change(draft);
        setDraft(null);
        e.currentTarget.releasePointerCapture(e.pointerId);
      }}
      onPointerCancel={() => setDraft(null)}
    >
      <path className="eq-zero" d="M 8 44 H 92" />
      <polyline points={bands.map((v, i) => point(i, v)).join(" ")} />
      {bands.map((v, i) => (
        <circle key={i} cx={8 + i * 21} cy={44 - v * 2.5} r="1.8" />
      ))}
    </svg>
  );
}
