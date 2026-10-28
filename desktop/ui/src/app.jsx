import React, { useEffect, useMemo, useRef, useState } from "react";
import { flushSync } from "react-dom";
import {
  ListenPage,
  SearchWelcome,
  NowPlayingPanel,
  EqualizerCurve,
} from "./LinerNotes";
import { designTokens } from "./tokens";
import { createRoot } from "react-dom/client";
import {
  HouseIcon,
  MagnifyingGlassIcon,
  StackIcon,
  HeartIcon,
  DownloadSimpleIcon,
  ChartBarIcon,
  GearSixIcon,
  PlusIcon,
  FolderOpenIcon,
  ArrowLeftIcon,
  DotsThreeIcon,
  XIcon,
  MinusIcon,
  SquareIcon,
  ArrowDownIcon,
  ArrowUpIcon,
  QueueIcon,
  PlayIcon,
  PauseIcon,
  MusicNotesIcon,
  CheckIcon,
  ArrowClockwiseIcon,
  ArrowsOutSimpleIcon,
  KeyboardIcon,
  FloppyDiskIcon,
  MicrophoneStageIcon,
  SpeakerHighIcon,
  TrashIcon,
  ExportIcon,
  UserIcon,
  ListIcon,
} from "@phosphor-icons/react";
import Player, { Cover, IconButton, time } from "./Player";
import "./style.css";
import "./liner-notes.css";
const api = window.melo;
const clean = (value) =>
  String(value || "")
    .toLocaleLowerCase()
    .normalize("NFD")
    .replace(/(?<=\p{Script=Latin})\p{M}+/gu, "")
    .normalize("NFC");
const duration = (ms) =>
  ms >= 3600000
    ? `${Math.floor(ms / 3600000)} h ${Math.floor(ms / 60000) % 60} min`
    : `${Math.floor(ms / 60000)} min`;
const bytes = (n) =>
  n >= 1048576
    ? `${(n / 1048576).toFixed(1)} MB`
    : `${Math.round(n / 1024)} KB`;
const modes = {
  automatic: ["Automatic", "Follow what you play and skip"],
  mood: ["Keep this mood", "Stay close to the song that started this session"],
  explore: ["Explore further", "Prefer unfamiliar songs and different artists"],
  avoid: ["Avoid repeats", "Leave previously heard songs out of autoplay"],
};
function App() {
  const [state, setState] = useState(null),
    [downloads, setDownloads] = useState([]),
    [route, setRoute] = useState({ page: "listen" }),
    [back, setBack] = useState([]),
    [query, setQuery] = useState(""),
    [suggestions, setSuggestions] = useState([]),
    [results, setResults] = useState({ items: [], cursor: "" }),
    [searchFilter, setSearchFilter] = useState("music_songs"),
    [version, setVersion] = useState("any"),
    [length, setLength] = useState("any"),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(""),
    [toast, setToast] = useState(""),
    [selected, setSelected] = useState(new Set()),
    [sort, setSort] = useState("added"),
    [localQuery, setLocalQuery] = useState(""),
    [menu, setMenu] = useState(null),
    [modal, setModal] = useState(null),
    [right, setRight] = useState(true),
    [artist, setArtist] = useState(null),
    [collection, setCollection] = useState(null);
  const [panel, setPanel] = useState("queue"),
    [moodBusy, setMoodBusy] = useState(false),
    [playContext, setPlayContext] = useState("Your queue");
  const [suggestionFocus, setSuggestionFocus] = useState(false);
  const searchInput = useRef(),
    requestId = useRef(0),
    toastTimer = useRef(),
    lastSelected = useRef(0);
  const notify = (message) => {
    setToast(
      typeof message === "string"
        ? message
        : message?.message || "Please try again.",
    );
    clearTimeout(toastTimer.current);
    toastTimer.current = setTimeout(() => setToast(""), 5000);
  };
  async function call(op, args = {}) {
    try {
      return await api.call(op, args);
    } catch (e) {
      notify(e);
      throw e;
    }
  }
  const act = (op, args = {}) => call(op, args).catch(() => {});
  const importMusic = (folder) =>
    call("import", { folder })
      .then((result) => {
        if (result) navigate("library");
      })
      .catch(() => {});
  const scene = (change) => {
    if (
      document.startViewTransition &&
      !matchMedia("(prefers-reduced-motion: reduce)").matches
    ) {
      const transition = document.startViewTransition(() => flushSync(change));
      transition.ready.catch(() => {});
      transition.finished.catch(() => {});
    } else change();
  };
  const showPanel = (value) =>
    scene(() => {
      setPanel(value);
      setRight(true);
    });
  async function startMood(value) {
    setMoodBusy(true);
    try {
      const result = await call("search", {
        query: value,
        filter: "music_songs",
        version: "any",
        duration: "any",
      });
      const songs = result.items.filter((t) => t.kind === "song");
      if (!songs.length) {
        notify("No songs came back. Try another starting point.");
        return false;
      }
      setPlayContext(value);
      if (state.queue.ids[state.queue.index])
        await call("queue", { op: "add", ids: [songs[0].id], next: true });
      else
        await call("queue", {
          op: "play",
          id: songs[0].id,
          ids: songs.map((t) => t.id),
        });
      return true;
    } catch {
      return false;
    } finally {
      setMoodBusy(false);
    }
  }
  const navigate = (page, extra = {}) =>
    scene(() => {
      setBack((items) => [...items, route]);
      setRoute({ page, ...extra });
      setSelected(new Set());
      setLocalQuery("");
      setMenu(null);
      setError("");
    });
  const goBack = () => {
    if (back.length) {
      setRoute(back.at(-1));
      setBack(back.slice(0, -1));
      setSelected(new Set());
      setError("");
    }
  };
  useEffect(() => {
    api
      .call("bootstrap")
      .then(setState)
      .catch((e) => setError(e.message));
    api
      .call("downloads")
      .then(setDownloads)
      .catch(() => {});
    const offs = [
      api.on("state", setState),
      api.on("downloads", setDownloads),
      api.on("notice", notify),
    ];
    return () => {
      offs.forEach((off) => off());
      clearTimeout(toastTimer.current);
    };
  }, []);
  useEffect(() => {
    if (query.trim().length < 2) {
      setSuggestions([]);
      return;
    }
    let live = true;
    const timer = setTimeout(
      () =>
        api
          .call("suggest", { query })
          .then((items) => {
            if (live) setSuggestions(items);
          })
          .catch(() => {}),
      450,
    );
    return () => {
      live = false;
      clearTimeout(timer);
    };
  }, [query]);
  useEffect(() => {
    function keys(e) {
      const input = e.target.closest(
        "input,textarea,select,[contenteditable=true]",
      );
      if (e.ctrlKey && e.key.toLowerCase() === "k") {
        e.preventDefault();
        searchInput.current?.focus();
        return;
      }
      if (e.key === "Escape") {
        setMenu(null);
        setModal(null);
        setSuggestions([]);
      }
      if (input) return;
      if (e.code === "Space" && !e.target.closest("button")) {
        e.preventDefault();
        act("queue", { op: "toggle" });
      }
      if (e.altKey && e.key === "ArrowRight") {
        e.preventDefault();
        act("queue", { op: "next" });
      } else if (e.altKey && e.key === "ArrowLeft") {
        e.preventDefault();
        goBack();
      } else if (e.key === "ArrowRight")
        window.dispatchEvent(
          new CustomEvent("melo:seek", { detail: { delta: 5 } }),
        );
      else if (e.key === "ArrowLeft")
        window.dispatchEvent(
          new CustomEvent("melo:seek", { detail: { delta: -5 } }),
        );
      if (e.ctrlKey && e.key.toLowerCase() === "m") {
        e.preventDefault();
        act("mini");
      }
      if (e.ctrlKey && e.shiftKey && e.key.toLowerCase() === "d" && state) {
        const id = state.queue.ids[state.queue.index];
        if (id) act("download", { ids: [id] });
      }
    }
    window.addEventListener("keydown", keys);
    return () => window.removeEventListener("keydown", keys);
  }, [state, back, route]);
  useEffect(() => {
    const drop = (e) => {
      if (!e.dataTransfer?.files?.length) return;
      e.preventDefault();
      api
        .dropped([...e.dataTransfer.files])
        .then(() => navigate("library"))
        .catch(notify);
    };
    const over = (e) => {
      if (e.dataTransfer?.types.includes("Files")) e.preventDefault();
    };
    window.addEventListener("drop", drop);
    window.addEventListener("dragover", over);
    return () => {
      window.removeEventListener("drop", drop);
      window.removeEventListener("dragover", over);
    };
  }, []);
  useEffect(() => {
    setSelected(new Set());
  }, [route.page, route.id]);
  async function search(value = query, filter = searchFilter, cursor = "") {
    if (!value.trim()) return;
    const token = ++requestId.current;
    setQuery(value);
    setSuggestions([]);
    setSuggestionFocus(false);
    searchInput.current?.blur();
    setBusy(true);
    setError("");
    if (route.page !== "search") navigate("search");
    try {
      const result = await call("search", {
        query: value,
        filter,
        version,
        duration: length,
        cursor,
      });
      if (token === requestId.current)
        setResults((old) => ({
          ...result,
          items: cursor
            ? [
                ...old.items,
                ...result.items.filter(
                  (t) => !old.items.some((x) => x.id === t.id),
                ),
              ]
            : result.items,
        }));
    } catch (e) {
      if (token === requestId.current) setError(e.message);
    } finally {
      if (token === requestId.current) setBusy(false);
    }
  }
  async function openArtist(track) {
    navigate("artist", { id: track.id });
    setArtist({
      profile: {
        ...track,
        title: track.kind === "artist" ? track.title : track.artist,
      },
      songs: { items: [] },
      albums: { items: [] },
    });
    setBusy(true);
    const token = ++requestId.current;
    try {
      const value = await call("artist", { id: track.id });
      if (token === requestId.current) setArtist(value);
    } catch (e) {
      setError(e.message);
    } finally {
      if (token === requestId.current) setBusy(false);
    }
  }
  async function openCollection(track, cursor = "") {
    if (!cursor) {
      navigate("collection", { id: track.id });
      setCollection({ title: track.title, items: [], cursor: "" });
    }
    setBusy(true);
    try {
      const value = await call("collection", { id: track.id, cursor });
      setCollection((old) => ({
        title: track.title,
        ...value,
        items: cursor
          ? [
              ...old.items,
              ...value.items.filter(
                (t) => !old.items.some((x) => x.id === t.id),
              ),
            ]
          : value.items,
      }));
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy(false);
    }
  }
  function play(track, list) {
    setPlayContext(
      route.page === "playlist"
        ? state.playlists.find((p) => p.id === route.id)?.name ||
            "Your playlist"
        : route.page === "search"
          ? `Search / ${query}`
          : route.page === "collection"
            ? collection?.title || "Your collection"
            : route.page === "artist"
              ? artist?.profile?.title || track.artist
              : route.page === "liked"
                ? "Liked songs"
                : "Your library",
    );
    if (track.kind === "artist") return openArtist(track);
    if (track.kind !== "song") return openCollection(track);
    act("queue", {
      op: "play",
      id: track.id,
      ids: list.filter((t) => t.kind === "song").map((t) => t.id),
    });
  }
  function context(track, event) {
    event.preventDefault();
    event.stopPropagation();
    setMenu({
      track,
      x: Math.min(event.clientX, window.innerWidth - 250),
      y: Math.min(event.clientY, window.innerHeight - 390),
    });
  }
  function addPlaylist(ids) {
    setModal({ type: "add-playlist", ids });
    setMenu(null);
  }
  async function createPlaylist(name, ids = []) {
    await call("playlist", { op: "create", name, ids });
    setModal(null);
  }
  if (!state)
    return (
      <div className="startup">
        <span className="wordmark">melo</span>
        <p>{error || "Opening your library…"}</p>
      </div>
    );
  const tracks = state.tracks,
    current = tracks[state.queue.ids[state.queue.index]],
    liked = new Set(state.liked),
    isDownloaded = (id) =>
      downloads.some((d) => d.track.id === id && d.status === "complete");
  const nav = [
    ["listen", "Listen", HouseIcon],
    ["search", "Search", MagnifyingGlassIcon],
    ["library", "Library", StackIcon],
    ["liked", "Favourites", HeartIcon],
    ["downloads", "Downloads", DownloadSimpleIcon],
    ["insights", "Insights", ChartBarIcon],
  ];
  const playlist = state.playlists.find((p) => p.id === route.id);
  let songs = [];
  if (route.page === "library")
    songs = Object.values(tracks).filter(
      (t) =>
        t.local ||
        state.liked.includes(t.id) ||
        state.history.includes(t.id) ||
        isDownloaded(t.id),
    );
  if (route.page === "liked")
    songs = state.liked.map((id) => tracks[id]).filter(Boolean);
  if (route.page === "playlist")
    songs = (playlist?.ids || []).map((id) => tracks[id]).filter(Boolean);
  if (route.page === "search") songs = results.items;
  if (route.page === "collection") songs = collection?.items || [];
  songs = songs
    .filter(
      (t) =>
        !localQuery ||
        clean(t.title + " " + t.artist + " " + (t.album || "")).includes(
          clean(localQuery),
        ),
    )
    .slice();
  if (sort === "title") songs.sort((a, b) => a.title.localeCompare(b.title));
  if (sort === "artist") songs.sort((a, b) => a.artist.localeCompare(b.artist));
  if (sort === "duration")
    songs.sort((a, b) => (a.seconds || 0) - (b.seconds || 0));
  function table(list, options = {}) {
    return (
      <SongTable
        tracks={list}
        liked={liked}
        current={current?.id}
        selected={selected}
        onSelect={(track, index, event) => {
          setSelected((previous) => {
            const next = new Set(
              event.ctrlKey || event.metaKey || event.shiftKey ? previous : [],
            );
            if (event.shiftKey) {
              for (
                let i = Math.min(lastSelected.current, index);
                i <= Math.max(lastSelected.current, index);
                i++
              )
                next.add(list[i].id);
            } else if (next.has(track.id)) next.delete(track.id);
            else next.add(track.id);
            lastSelected.current = index;
            return next;
          });
        }}
        onSelectAll={() =>
          setSelected(
            selected.size === list.length
              ? new Set()
              : new Set(list.map((t) => t.id)),
          )
        }
        play={play}
        like={(id) => act("like", { ids: [id] })}
        menu={context}
        artist={openArtist}
        {...options}
      />
    );
  }
  return (
    <div
      className={
        "app theme-" +
        state.settings.theme +
        (state.mini ? " mini" : "") +
        (right ? "" : " no-inspector") +
        " page-" +
        route.page
      }
    >
      <div className="titlebar">
        <span>
          Melo <small>for Windows</small>
        </span>
        <div>
          <button
            aria-label="Minimize"
            onClick={() => act("window", { op: "minimize" })}
          >
            <MinusIcon />
          </button>
          <button
            aria-label="Maximize"
            onClick={() => act("window", { op: "maximize" })}
          >
            <SquareIcon size={13} />
          </button>
          <button
            aria-label="Close"
            className="window-close"
            onClick={() => act("window", { op: "close" })}
          >
            <XIcon />
          </button>
        </div>
      </div>
      <aside className="sidebar">
        <button className="wordmark" onClick={() => navigate("listen")}>
          melo
        </button>
        <nav aria-label="Main navigation">
          {nav.map(([page, label, Icon]) => (
            <button
              key={page}
              className={route.page === page ? "selected" : ""}
              onClick={() => navigate(page)}
            >
              <Icon
                size={21}
                weight={route.page === page ? "fill" : "regular"}
              />
              {label}
              {page === "downloads" &&
                downloads.some((d) =>
                  ["queued", "preparing", "downloading"].includes(d.status),
                ) && <i className="activity-dot" />}
            </button>
          ))}
        </nav>
        <div className="sidebar-label">
          Your playlists
          <IconButton
            label="Create playlist"
            onClick={() => setModal({ type: "create-playlist" })}
          >
            <PlusIcon size={16} />
          </IconButton>
        </div>
        <div className="playlist-nav">
          {state.playlists.map((list) => (
            <button
              key={list.id}
              className={route.id === list.id ? "selected" : ""}
              onClick={() => navigate("playlist", { id: list.id })}
            >
              <span className="playlist-marker">{list.name.slice(0, 1)}</span>
              <span>{list.name}</span>
              <small>{list.ids.length}</small>
            </button>
          ))}
          {!state.playlists.length && (
            <button
              className="subtle-link"
              onClick={() => setModal({ type: "create-playlist" })}
            >
              Make your first playlist
            </button>
          )}
        </div>
        <div className="sidebar-bottom">
          <button onClick={() => importMusic(true)}>
            <FolderOpenIcon size={20} />
            Import a folder
          </button>
          <button
            className={route.page === "settings" ? "selected" : ""}
            onClick={() => navigate("settings")}
          >
            <GearSixIcon size={20} />
            Settings
          </button>
          <small>Music, kept close.</small>
        </div>
      </aside>
      <div className="workspace">
        <header className="toolbar">
          <IconButton label="Back" disabled={!back.length} onClick={goBack}>
            <ArrowLeftIcon />
          </IconButton>
          <form
            className="global-search"
            onSubmit={(e) => {
              e.preventDefault();
              search();
            }}
          >
            <MagnifyingGlassIcon size={20} />
            <input
              ref={searchInput}
              aria-label="Search music"
              placeholder="Songs, artists, albums…"
              value={query}
              onFocus={() => setSuggestionFocus(true)}
              onBlur={() => setTimeout(() => setSuggestionFocus(false), 120)}
              onChange={(e) => setQuery(e.target.value)}
            />
            <kbd>Ctrl K</kbd>
            {suggestionFocus && suggestions.length > 0 && (
              <div className="suggestions">
                {suggestions.map((text) => (
                  <button type="button" key={text} onClick={() => search(text)}>
                    <MagnifyingGlassIcon size={16} />
                    {text}
                  </button>
                ))}
              </div>
            )}
          </form>
          <IconButton
            label="Keyboard shortcuts"
            onClick={() => setModal({ type: "shortcuts" })}
          >
            <KeyboardIcon />
          </IconButton>
          <IconButton
            label={right ? "Hide queue" : "Show queue"}
            onClick={() => setRight(!right)}
            active={right}
          >
            <QueueIcon />
          </IconButton>
        </header>
        <main
          key={route.page + ":" + (route.id || "")}
          className="content"
          onClick={() => {
            if (suggestions.length) setSuggestions([]);
          }}
        >
          {route.page === "listen" && (
            <ListenPage
              state={state}
              current={current}
              play={play}
              resume={() => act("queue", { op: "toggle" })}
              search={search}
              importMusic={() => importMusic(true)}
              navigate={navigate}
              table={table}
              startMood={startMood}
              busy={moodBusy}
            />
          )}
          {["library", "liked", "playlist", "search", "collection"].includes(
            route.page,
          ) && (
            <>
              <div className="page-heading">
                <div>
                  <div className="eyebrow">
                    {route.page === "search"
                      ? "THE CATALOGUE"
                      : "YOUR COLLECTION"}
                  </div>
                  <h1>
                    {
                      {
                        library: "Library",
                        liked: "Favourites",
                        playlist: playlist?.name || "Playlist",
                        search: "Search",
                        collection: collection?.title || "Collection",
                      }[route.page]
                    }
                  </h1>
                </div>
                {route.page === "library" && (
                  <button
                    className="secondary"
                    onClick={() => importMusic(false)}
                  >
                    <PlusIcon />
                    Import files
                  </button>
                )}
                {route.page === "playlist" && (
                  <div className="button-row">
                    <IconButton
                      label="Export playlist"
                      onClick={() =>
                        act("exportPlaylist", { ids: playlist.ids })
                      }
                    >
                      <ExportIcon />
                    </IconButton>
                    <IconButton
                      label="Rename playlist"
                      onClick={() =>
                        setModal({ type: "rename-playlist", playlist })
                      }
                    >
                      <FloppyDiskIcon />
                    </IconButton>
                    <IconButton
                      label="Delete playlist"
                      onClick={() =>
                        setModal({ type: "delete-playlist", playlist })
                      }
                    >
                      <TrashIcon />
                    </IconButton>
                  </div>
                )}
              </div>
              {route.page === "search" && (
                <>
                  <div className="text-tabs" role="tablist">
                    {[
                      ["music_songs", "Songs"],
                      ["music_videos", "Videos"],
                      ["music_albums", "Albums"],
                      ["music_playlists", "Playlists"],
                      ["music_artists", "Artists"],
                    ].map(([value, label]) => (
                      <button
                        role="tab"
                        aria-selected={searchFilter === value}
                        key={value}
                        className={searchFilter === value ? "selected" : ""}
                        onClick={() => {
                          setSearchFilter(value);
                          search(query, value);
                        }}
                      >
                        {label}
                      </button>
                    ))}
                  </div>
                  {["music_songs", "music_videos"].includes(searchFilter) && (
                    <div className="search-filters">
                      <label>
                        Version
                        <select
                          aria-label="Recording version"
                          value={version}
                          onChange={(e) => {
                            setVersion(e.target.value);
                          }}
                        >
                          <option value="any">Any version</option>
                          <option value="original">Original</option>
                          <option value="live">Live</option>
                          <option value="remix">Remix</option>
                          <option value="cover">Cover</option>
                        </select>
                      </label>
                      <label>
                        Length
                        <select
                          aria-label="Duration filter"
                          value={length}
                          onChange={(e) => setLength(e.target.value)}
                        >
                          <option value="any">Any length</option>
                          <option value="short">Under 3 min</option>
                          <option value="medium">3–5 min</option>
                          <option value="long">Over 5 min</option>
                        </select>
                      </label>
                      <button className="text-link" onClick={() => search()}>
                        Apply filters
                      </button>
                    </div>
                  )}
                </>
              )}
              {route.page === "library" && (
                <>
                  <p className="eyebrow library-stats">
                    {songs.length} songs / {state.playlists.length} playlists /{" "}
                    {downloads.filter((d) => d.status === "complete").length}{" "}
                    offline
                  </p>
                  <div className="library-filters">
                    <button onClick={() => navigate("liked")}>
                      Liked songs
                    </button>
                    <button onClick={() => navigate("downloads")}>
                      Downloaded
                      {downloads.some((d) =>
                        ["queued", "preparing", "downloading"].includes(
                          d.status,
                        ),
                      )
                        ? " / in progress"
                        : ""}
                    </button>
                    <button onClick={() => navigate("insights")}>
                      Your listening insights <ArrowUpIcon />
                    </button>
                    <button
                      onClick={() => setModal({ type: "create-playlist" })}
                    >
                      New playlist <PlusIcon />
                    </button>
                  </div>
                </>
              )}
              {route.page === "search" && !query.trim() && (
                <SearchWelcome recent={state.recentSearches} search={search} />
              )}
              {route.page === "search" && songs[0] && (
                <button
                  className="search-top-result"
                  onClick={() => play(songs[0], songs)}
                >
                  <Cover track={songs[0]} />
                  <div>
                    <span className="eyebrow">
                      {query.startsWith("http")
                        ? "Play this link"
                        : "Top result"}
                    </span>
                    <h2>{songs[0].title}</h2>
                    <p>{songs[0].artist}</p>
                  </div>
                  <PlayIcon weight="fill" />
                </button>
              )}
              <div className="collection-tools">
                <span className="muted">
                  {songs.length} {songs.length === 1 ? "item" : "items"}
                </span>
                <div>
                  {songs.some((t) => t.kind === "song") && (
                    <button
                      className="primary small"
                      onClick={() =>
                        play(
                          songs.find((t) => t.kind === "song"),
                          songs,
                        )
                      }
                    >
                      <PlayIcon weight="fill" />
                      Play
                    </button>
                  )}
                  {route.page !== "search" && (
                    <input
                      aria-label="Filter library"
                      placeholder="Filter this collection"
                      value={localQuery}
                      onChange={(e) => setLocalQuery(e.target.value)}
                    />
                  )}
                  <select
                    aria-label="Sort songs"
                    value={sort}
                    onChange={(e) => setSort(e.target.value)}
                  >
                    <option value="added">Collection order</option>
                    <option value="title">Song title</option>
                    <option value="artist">Artist</option>
                    <option value="duration">Duration</option>
                  </select>
                </div>
              </div>
              {selected.size > 0 && (
                <div className="selection-bar">
                  <strong>{selected.size} selected</strong>
                  <button
                    onClick={() =>
                      act("queue", { op: "add", ids: [...selected] })
                    }
                  >
                    Add to queue
                  </button>
                  <button onClick={() => addPlaylist([...selected])}>
                    Add to playlist
                  </button>
                  <button
                    onClick={() => act("download", { ids: [...selected] })}
                  >
                    Download
                  </button>
                  {route.page === "playlist" && (
                    <button
                      onClick={() => {
                        act("playlist", {
                          op: "remove",
                          id: playlist.id,
                          ids: [...selected],
                        });
                        setSelected(new Set());
                      }}
                    >
                      Remove
                    </button>
                  )}
                  <button
                    onClick={() => setSelected(new Set())}
                    aria-label="Clear selection"
                  >
                    <XIcon />
                  </button>
                </div>
              )}
              {busy && !songs.length ? (
                <Skeleton />
              ) : songs.length ? (
                table(songs)
              ) : route.page === "search" && !query.trim() ? null : (
                <Empty
                  icon={
                    route.page === "search"
                      ? MagnifyingGlassIcon
                      : MusicNotesIcon
                  }
                  title={
                    route.page === "search"
                      ? "Find your next listen"
                      : route.page === "liked"
                        ? "Keep the songs you love"
                        : "Room for your music"
                  }
                  text={
                    route.page === "search"
                      ? "Search for a title, artist, album, or paste a YouTube Music link."
                      : "Import a folder, like a song, or add music from search."
                  }
                />
              )}
              {route.page === "search" && results.suggestion && (
                <button
                  className="text-link"
                  onClick={() => search(results.suggestion)}
                >
                  Try “{results.suggestion}”
                </button>
              )}
              {route.page === "search" && results.cursor && (
                <button
                  className="secondary more"
                  disabled={busy}
                  onClick={() => search(query, searchFilter, results.cursor)}
                >
                  {busy ? "Loading…" : "More results"}
                </button>
              )}
              {route.page === "collection" && collection?.cursor && (
                <button
                  className="secondary more"
                  disabled={busy}
                  onClick={() =>
                    openCollection(tracks[route.id], collection.cursor)
                  }
                >
                  More tracks
                </button>
              )}
            </>
          )}
          {route.page === "artist" && artist && (
            <ArtistPage
              artist={artist}
              state={state}
              busy={busy}
              table={table}
              play={play}
              open={openCollection}
            />
          )}
          {route.page === "downloads" && (
            <DownloadsPage
              entries={downloads}
              act={act}
              play={play}
              state={state}
            />
          )}
          {route.page === "insights" && (
            <InsightsPage
              call={call}
              play={play}
              artist={openArtist}
              state={state}
            />
          )}
          {route.page === "settings" && (
            <SettingsPage settings={state.settings} act={act} />
          )}
          {route.page === "lyrics" && (
            <LyricsPage track={current} call={call} notice={notify} />
          )}
          {error && (
            <div className="inline-error" role="alert">
              {error}
              <button onClick={() => setError("")} aria-label="Dismiss error">
                <XIcon />
              </button>
            </div>
          )}
        </main>
      </div>
      {right && (
        <aside className="queue-inspector" aria-label="Listening panel">
          <div
            className="panel-tabs"
            role="tablist"
            aria-label="Listening panel"
          >
            <button
              role="tab"
              aria-selected={panel === "now"}
              onClick={() => showPanel("now")}
            >
              Sleeve
            </button>
            <button
              role="tab"
              aria-selected={panel === "queue"}
              onClick={() => showPanel("queue")}
            >
              Queue
            </button>
            <button
              role="tab"
              aria-selected={panel === "lyrics"}
              onClick={() => showPanel("lyrics")}
            >
              Lyrics
            </button>
          </div>
          {panel === "now" ? (
            <NowPlayingPanel
              state={state}
              track={current}
              openArtist={openArtist}
              like={(id) => act("like", { ids: [id] })}
              onLyrics={() => showPanel("lyrics")}
              context={playContext}
            />
          ) : panel === "lyrics" ? (
            <div className="panel-lyrics">
              <LyricsPage track={current} call={call} notice={notify} />
            </div>
          ) : (
            <>
              <div className="inspector-heading">
                <h3>Up next</h3>
                <IconButton
                  label="Clear up next"
                  onClick={() => act("queue", { op: "clear" })}
                >
                  <TrashIcon size={18} />
                </IconButton>
              </div>
              <label className="session-label">
                This listening session
                <select
                  aria-label="Listening-session mode"
                  value={state.sessionMode}
                  onChange={(e) => act("session", { mode: e.target.value })}
                >
                  {Object.entries(modes).map(([value, [label]]) => (
                    <option key={value} value={value}>
                      {label}
                    </option>
                  ))}
                </select>
              </label>
              <p className="session-description">
                {modes[state.sessionMode][1]}
              </p>
              <div className="queue-list">
                {state.queue.ids.length ? (
                  state.queue.ids.map((id, index) => {
                    const t = tracks[id];
                    if (!t) return null;
                    return (
                      <div
                        className={
                          "queue-row " +
                          (index === state.queue.index ? "current" : "")
                        }
                        key={id + ":" + index}
                        draggable
                        onDragStart={(e) =>
                          e.dataTransfer.setData(
                            "application/melo-queue",
                            String(index),
                          )
                        }
                        onDragOver={(e) => {
                          if (
                            e.dataTransfer.types.includes(
                              "application/melo-queue",
                            )
                          )
                            e.preventDefault();
                        }}
                        onDrop={(e) => {
                          const from = e.dataTransfer.getData(
                            "application/melo-queue",
                          );
                          if (from !== "") {
                            e.preventDefault();
                            act("queue", {
                              op: "move",
                              from: Number(from),
                              to: index,
                            });
                          }
                        }}
                      >
                        <button
                          className="queue-song"
                          onClick={() => act("queue", { op: "jump", index })}
                        >
                          <span className="queue-number">
                            {index === state.queue.index ? (
                              <span
                                className={
                                  state.playing ? "playing-bars" : "paused-bars"
                                }
                              >
                                ▥
                              </span>
                            ) : (
                              String(index + 1).padStart(2, "0")
                            )}
                          </span>
                          <Cover track={t} />
                          <span>
                            <strong>{t.title}</strong>
                            <small>
                              {t.artist}
                              {state.queue.auto.includes(id)
                                ? " · Autoplay"
                                : ""}
                            </small>
                          </span>
                        </button>
                        <IconButton
                          label={"Remove " + t.title + " from queue"}
                          onClick={() => act("queue", { op: "remove", id })}
                        >
                          <XIcon size={15} />
                        </IconButton>
                      </div>
                    );
                  })
                ) : (
                  <div className="queue-empty">
                    <QueueIcon size={36} />
                    <p>Nothing queued</p>
                    <span>Play a song, or add one from its options.</span>
                  </div>
                )}
              </div>
              <div className="inspector-footer">
                <KeyboardIcon size={16} />
                <span>Space to play · Alt → to skip</span>
              </div>
            </>
          )}
        </aside>
      )}
      <Player
        state={state}
        notice={notify}
        onLyrics={() => showPanel("lyrics")}
        onQueue={() =>
          right && panel === "queue" ? setRight(false) : showPanel("queue")
        }
        onSleeve={() => showPanel("now")}
        sleeveOpen={right && panel === "now"}
      />
      {menu && (
        <>
          <div
            className="menu-backdrop"
            onClick={() => setMenu(null)}
            onContextMenu={(e) => {
              e.preventDefault();
              setMenu(null);
            }}
          />
          <div
            className="context-menu"
            role="menu"
            style={{ left: menu.x, top: menu.y }}
          >
            <small>{menu.track.title}</small>
            {[
              [
                "Play next",
                () =>
                  act("queue", { op: "add", ids: [menu.track.id], next: true }),
              ],
              [
                "Add to queue",
                () => act("queue", { op: "add", ids: [menu.track.id] }),
              ],
              ["Add to playlist", () => addPlaylist([menu.track.id])],
              ["View artist", () => openArtist(menu.track)],
              ...(!menu.track.local
                ? [
                    [
                      "Download",
                      () => {
                        act("download", { ids: [menu.track.id] });
                        notify("Added to downloads");
                      },
                    ],
                  ]
                : []),
              [
                liked.has(menu.track.id)
                  ? "Remove favourite"
                  : "Add to favourites",
                () => act("like", { ids: [menu.track.id] }),
              ],
              ...(menu.track.local || isDownloaded(menu.track.id)
                ? [
                    [
                      "Show in Explorer",
                      () => act("reveal", { id: menu.track.id }),
                    ],
                  ]
                : []),
              ["Less like this", () => act("dismiss", { id: menu.track.id })],
            ].map(([label, action]) => (
              <button
                role="menuitem"
                key={label}
                onClick={() => {
                  setMenu(null);
                  action();
                }}
              >
                {label}
              </button>
            ))}
          </div>
        </>
      )}
      {modal && (
        <Modal
          modal={modal}
          close={() => setModal(null)}
          playlists={state.playlists}
          create={createPlaylist}
          act={act}
        />
      )}
      {toast && (
        <div className="toast" role="status">
          {toast}
          <button aria-label="Dismiss message" onClick={() => setToast("")}>
            <XIcon />
          </button>
        </div>
      )}
    </div>
  );
}
function Section({ title, action, onAction }) {
  return (
    <div className="section-heading">
      <h3>{title}</h3>
      {action && (
        <button className="text-link" onClick={onAction}>
          {action}
          <ArrowUpIcon style={{ transform: "rotate(45deg)" }} size={16} />
        </button>
      )}
    </div>
  );
}
function Empty({ icon: Icon, title, text }) {
  return (
    <div className="empty-state">
      <Icon size={34} weight="light" />
      <h3>{title}</h3>
      <p>{text}</p>
    </div>
  );
}
function Skeleton() {
  return (
    <div className="skeleton" aria-label="Loading results">
      {[1, 2, 3, 4, 5].map((i) => (
        <div key={i}>
          <i />
          <span />
          <small />
        </div>
      ))}
    </div>
  );
}
function SongTable({
  tracks,
  liked,
  current,
  selected,
  onSelect,
  onSelectAll,
  play,
  like,
  menu,
  artist,
  compact = false,
}) {
  const [limit, setLimit] = useState(200);
  useEffect(() => setLimit(200), [tracks.length]);
  return (
    <>
      <div
        className={"song-table " + (compact ? "compact" : "")}
        role="table"
        aria-label="Songs"
      >
        {!compact && (
          <div className="table-heading" role="row">
            <input
              aria-label="Select all songs"
              type="checkbox"
              checked={tracks.length > 0 && selected.size === tracks.length}
              onChange={onSelectAll}
            />
            <span>#</span>
            <span>Title</span>
            <span className="album-column">Album / artist</span>
            <span>Time</span>
            <span />
          </div>
        )}
        {tracks.slice(0, limit).map((track, index) => (
          <div
            role="row"
            key={track.id}
            className={
              "song-row " +
              (current === track.id ? "current " : "") +
              (selected.has(track.id) ? "checked" : "")
            }
            onClick={(event) => onSelect(track, index, event)}
            onDoubleClick={() => play(track, tracks)}
            onContextMenu={(e) => menu(track, e)}
          >
            {!compact && (
              <input
                type="checkbox"
                aria-label={"Select " + track.title}
                checked={selected.has(track.id)}
                onClick={(e) => e.stopPropagation()}
                onChange={(e) => onSelect(track, index, { ctrlKey: true })}
              />
            )}
            <span className="row-index">
              {current === track.id ? (
                <SpeakerHighIcon size={16} />
              ) : (
                String(index + 1).padStart(2, "0")
              )}
            </span>
            <div className="song-name">
              <Cover track={track} />
              <div>
                <button
                  onClick={(e) => {
                    e.stopPropagation();
                    play(track, tracks);
                  }}
                >
                  {track.title}
                </button>
                <button
                  className="artist-link"
                  onClick={(e) => {
                    e.stopPropagation();
                    artist(track);
                  }}
                >
                  {track.artist}
                </button>
              </div>
            </div>
            <span className="album-column">{track.album || track.artist}</span>
            <time>
              {track.kind === "song"
                ? track.seconds > 0
                  ? time(track.seconds)
                  : "—"
                : track.kind}
            </time>
            <div className="row-actions">
              {track.kind === "song" && (
                <IconButton
                  label={
                    (liked.has(track.id) ? "Unlike " : "Like ") + track.title
                  }
                  active={liked.has(track.id)}
                  onClick={(e) => {
                    e.stopPropagation();
                    like(track.id);
                  }}
                >
                  <HeartIcon
                    size={19}
                    weight={liked.has(track.id) ? "fill" : "regular"}
                  />
                </IconButton>
              )}
              <IconButton
                label={"Options for " + track.title}
                onClick={(e) => menu(track, e)}
              >
                <DotsThreeIcon size={22} />
              </IconButton>
            </div>
          </div>
        ))}
      </div>
      {tracks.length > limit && (
        <button
          className="secondary more"
          onClick={() => setLimit(limit + 200)}
        >
          Show more songs
        </button>
      )}
    </>
  );
}
function ArtistPage({ artist, state, busy, table, play, open }) {
  const [tab, setTab] = useState("Songs"),
    profile = artist.profile,
    name = profile.title;
  const matches = (t) =>
    clean(t.artist.replace(/ - Topic$/, "")).split(/,| & | feat/)[0] ===
    clean(name);
  const favourites = state.liked
      .map((id) => state.tracks[id])
      .filter(Boolean)
      .filter(matches),
    history = state.history
      .map((id) => state.tracks[id])
      .filter(Boolean)
      .filter(matches),
    songs = [...(artist.songs?.items || []), ...favourites, ...history].filter(
      (t, i, list) => list.findIndex((x) => x.id === t.id) === i,
    );
  const list =
    tab === "Albums"
      ? artist.albums?.items || []
      : tab === "Favourites"
        ? favourites
        : tab === "History"
          ? history
          : songs;
  return (
    <>
      <div className="eyebrow">ARTIST</div>
      <section className="artist-header">
        <Cover track={profile} />
        <div>
          <h1>{name}</h1>
          <p>
            {favourites.length} favourites · {history.length} recently played
          </p>
          <div className="button-row">
            <button
              className="primary"
              disabled={!songs.length}
              onClick={() => play(songs[0], songs)}
            >
              <PlayIcon weight="fill" />
              Play songs
            </button>
          </div>
        </div>
      </section>
      {profile.description && (
        <details className="biography">
          <summary>About {name}</summary>
          <p>{profile.description}</p>
        </details>
      )}
      <div className="text-tabs">
        {["Songs", "Albums", "Favourites", "History"].map((label) => (
          <button
            key={label}
            className={tab === label ? "selected" : ""}
            onClick={() => setTab(label)}
          >
            {label}
          </button>
        ))}
      </div>
      {busy && !list.length ? (
        <Skeleton />
      ) : tab === "Albums" ? (
        <div className="album-grid">
          {list.map((album) => (
            <button key={album.id} onClick={() => open(album)}>
              <Cover track={album} />
              <strong>{album.title}</strong>
              <span>{album.artist}</span>
            </button>
          ))}
        </div>
      ) : list.length ? (
        table(list)
      ) : (
        <Empty
          icon={UserIcon}
          title="Nothing here yet"
          text="Your favourites and played songs by this artist will collect here."
        />
      )}
    </>
  );
}
function DownloadsPage({ entries, act, play, state }) {
  return (
    <>
      <div className="eyebrow">SAVED ON THIS COMPUTER</div>
      <div className="page-heading">
        <h1>Downloads</h1>
        <button className="secondary" onClick={() => act("downloadFolder")}>
          <FolderOpenIcon />
          Download folder
        </button>
      </div>
      <p className="muted">
        Resumable transfers. Original audio. Ready offline when complete.
      </p>
      <div className="collection-tools">
        <span>
          {entries.filter((e) => e.status === "complete").length} ready offline
        </span>
        <div>
          <button
            className="text-link"
            onClick={() => act("downloadAction", { all: true, op: "pause" })}
          >
            Pause all
          </button>
          <button
            className="text-link"
            onClick={() => act("downloadAction", { all: true, op: "retry" })}
          >
            Resume / retry all
          </button>
        </div>
      </div>
      {!entries.length ? (
        <Empty
          icon={DownloadSimpleIcon}
          title="Take a few favourites offline"
          text="Choose Download from a song's options. Select several songs to download them as a batch."
        />
      ) : (
        entries.map((entry) => (
          <div className="download-row" key={entry.token}>
            <Cover track={entry.track} />
            <div className="download-info">
              <strong>{entry.track.title}</strong>
              <span>
                {entry.status === "complete"
                  ? "Ready offline · " + bytes(entry.bytes)
                  : entry.message ||
                    {
                      queued: "Waiting in queue",
                      preparing: "Preparing audio",
                      paused: "Paused",
                      failed: "Download failed",
                      downloading: `${bytes(entry.bytes)}${entry.total ? " / " + bytes(entry.total) : ""}${entry.speed ? " · " + bytes(entry.speed) + "/s" : ""}${entry.eta ? " · " + entry.eta + "s left" : ""}`,
                    }[entry.status]}
              </span>
              {entry.status === "downloading" && (
                <progress
                  max={entry.total || 1}
                  value={entry.total ? entry.bytes : undefined}
                />
              )}
            </div>
            <div className="download-actions">
              {entry.status === "complete" ? (
                <>
                  <IconButton
                    label={"Play " + entry.track.title}
                    onClick={() =>
                      play(
                        entry.track,
                        entries
                          .filter((e) => e.status === "complete")
                          .map((e) => e.track),
                      )
                    }
                  >
                    <PlayIcon weight="fill" />
                  </IconButton>
                  <IconButton
                    label="Show in Explorer"
                    onClick={() => act("reveal", { id: entry.track.id })}
                  >
                    <FolderOpenIcon />
                  </IconButton>
                </>
              ) : ["paused", "failed"].includes(entry.status) ? (
                <IconButton
                  label="Resume download"
                  onClick={() =>
                    act("downloadAction", { token: entry.token, op: "resume" })
                  }
                >
                  <PlayIcon />
                </IconButton>
              ) : (
                <IconButton
                  label="Pause download"
                  onClick={() =>
                    act("downloadAction", { token: entry.token, op: "pause" })
                  }
                >
                  <PauseIcon />
                </IconButton>
              )}
              <IconButton
                label={
                  entry.status === "complete"
                    ? "Remove from list (keep file)"
                    : "Cancel download"
                }
                onClick={() =>
                  act("downloadAction", { token: entry.token, op: "remove" })
                }
              >
                <XIcon />
              </IconButton>
            </div>
          </div>
        ))
      )}
    </>
  );
}
function InsightsPage({ call, play, artist, state }) {
  const [period, setPeriod] = useState("week"),
    [offset, setOffset] = useState(0),
    [data, setData] = useState(null);
  useEffect(() => {
    let live = true;
    call("insights", { period, offset })
      .then((value) => {
        if (live) setData(value);
      })
      .catch(() => {});
    return () => {
      live = false;
    };
  }, [period, offset]);
  return (
    <>
      <div className="eyebrow">ONLY ON THIS DEVICE</div>
      <h1>Listening insights</h1>
      <div className="collection-tools">
        <div className="text-tabs">
          {["week", "month"].map((p) => (
            <button
              key={p}
              className={period === p ? "selected" : ""}
              onClick={() => {
                setPeriod(p);
                setOffset(0);
              }}
            >
              {p === "week" ? "Week" : "Month"}
            </button>
          ))}
        </div>
        <div>
          <IconButton
            label="Previous period"
            onClick={() => setOffset(offset - 1)}
          >
            <ArrowLeftIcon />
          </IconButton>
          <span className="period-label">
            {data &&
              new Date(data.start).toLocaleDateString(undefined, {
                month: "long",
                day: period === "week" ? "numeric" : undefined,
                year: "numeric",
              })}
          </span>
          <IconButton
            label="Next period"
            disabled={!offset}
            onClick={() => setOffset(offset + 1)}
          >
            <ArrowLeftIcon style={{ transform: "rotate(180deg)" }} />
          </IconButton>
        </div>
      </div>
      {data && (
        <>
          <section className="insight-summary">
            <div>
              <span className="eyebrow">Time listening</span>
              <h2>{duration(data.ms)}</h2>
            </div>
            <div>
              <strong>{data.plays}</strong>
              <span>Plays</span>
            </div>
            <div>
              <strong>{data.days.filter((d) => d.ms > 0).length}</strong>
              <span>Active days</span>
            </div>
          </section>
          <div
            className="activity-chart"
            role="img"
            aria-label={data.days
              .map((d) => `${d.date}: ${Math.floor(d.ms / 60000)} minutes`)
              .join(", ")}
          >
            {data.days.map((day) => (
              <div key={day.date} title={day.date + " · " + duration(day.ms)}>
                <span
                  style={{
                    height:
                      Math.max(
                        2,
                        (day.ms / Math.max(1, ...data.days.map((d) => d.ms))) *
                          100,
                      ) + "%",
                  }}
                />
                <small>{day.date.slice(-2)}</small>
              </div>
            ))}
          </div>
          {data.tracks.length ? (
            <div className="insight-columns">
              <div>
                <Section title="Top songs" />
                {data.tracks.slice(0, 12).map((row, i) => (
                  <button
                    className="insight-row"
                    key={row.track.id}
                    onClick={() =>
                      play(
                        row.track,
                        data.tracks.map((t) => t.track),
                      )
                    }
                  >
                    <small>{String(i + 1).padStart(2, "0")}</small>
                    <Cover track={row.track} />
                    <span>
                      <strong>{row.track.title}</strong>
                      <small>{row.track.artist}</small>
                    </span>
                    <time>{duration(row.ms)}</time>
                  </button>
                ))}
              </div>
              <div>
                <Section title="Top artists" />
                {data.artists.slice(0, 12).map((row, i) => (
                  <div className="insight-row" key={row.name}>
                    <small>{String(i + 1).padStart(2, "0")}</small>
                    <Cover track={{ title: row.name, artwork: row.artwork }} />
                    <span>
                      <strong>{row.name}</strong>
                      <small>{row.plays} plays</small>
                    </span>
                    <time>{duration(row.ms)}</time>
                  </div>
                ))}
              </div>
            </div>
          ) : (
            <Empty
              icon={ChartBarIcon}
              title="Your listening starts here"
              text="Weekly and monthly insights build as you play music. No listening data leaves this computer."
            />
          )}
        </>
      )}
    </>
  );
}
function SettingsPage({ settings: s, act }) {
  const update = (value) => act("settings", value);
  return (
    <>
      <div className="eyebrow">MAKE IT YOURS</div>
      <h1>Settings</h1>
      <Section title="Appearance" />
      <div className="theme-options">
        {Object.keys(designTokens.themes)
          .map((value) => [
            value,
            { light: "Light", dark: "Dark", amoled: "AMOLED" }[value],
          ])
          .map(([value, label]) => (
            <button
              key={value}
              className={s.theme === value ? "selected" : ""}
              aria-pressed={s.theme === value}
              onClick={() => update({ theme: value })}
            >
              <div className={"theme-swatch " + value}>
                <i />
                <span />
                <span />
              </div>
              {label}
              {s.theme === value && <CheckIcon />}
            </button>
          ))}
      </div>
      <Section title="Sound" />
      <div className="settings-row">
        <div>
          <strong>Equalizer</strong>
          <span>Adjust the five bands, or start from a preset.</span>
        </div>
        <select
          aria-label="Equalizer preset"
          defaultValue="flat"
          onChange={(e) =>
            update({
              eq: {
                flat: [0, 0, 0, 0, 0],
                warm: [3, 2, 0, -1, -1],
                vocal: [-2, -1, 3, 2, 0],
                bright: [-1, 0, 1, 3, 4],
              }[e.target.value],
            })
          }
        >
          <option value="flat">Flat</option>
          <option value="warm">Warm</option>
          <option value="vocal">Vocals</option>
          <option value="bright">Bright</option>
        </select>
      </div>
      <EqualizerCurve values={s.eq} change={(eq) => update({ eq })} />
      <div className="eq-bands">
        {[60, 230, 910, 3600, 14000].map((hz, index) => (
          <label key={hz}>
            <span>{hz < 1000 ? hz + " Hz" : hz / 1000 + " kHz"}</span>
            <input
              type="range"
              aria-label={"Equalizer " + hz + " Hz"}
              min="-12"
              max="12"
              step="1"
              value={s.eq[index]}
              onChange={(e) =>
                update({
                  eq: s.eq.map((v, i) =>
                    i === index ? Number(e.target.value) : v,
                  ),
                })
              }
            />
            <small>
              {s.eq[index] > 0 ? "+" : ""}
              {s.eq[index]} dB
            </small>
          </label>
        ))}
      </div>
      <RangeSetting
        label="Bass"
        description="A gentle lift below 110 Hz."
        value={s.bass}
        min={0}
        max={12}
        unit=" dB"
        change={(v) => update({ bass: v })}
      />
      <RangeSetting
        label="Playback speed"
        description="Adjust speed while keeping the original pitch."
        value={s.speed}
        min={0.5}
        max={2}
        step={0.05}
        unit="×"
        change={(v) => update({ speed: v })}
      />
      <RangeSetting
        label="Crossfade"
        description="Overlap the end of one song with the next when its audio is ready."
        value={s.crossfade}
        min={0}
        max={12}
        unit=" s"
        change={(v) => update({ crossfade: v })}
      />
      <Switch
        label="Volume normalization"
        description="Reduce sudden volume differences during playback."
        value={s.normalize}
        change={(v) => update({ normalize: v })}
      />
      <Switch
        label="Highest audio quality"
        description="Prefer the best available original audio stream."
        value={s.highQuality !== false}
        change={(v) => update({ highQuality: v })}
      />
      <Switch
        label="Autoplay similar songs"
        description="Keep going when your queue runs low."
        value={s.autoplay}
        change={(v) => update({ autoplay: v })}
      />
      <Section title="Downloads" />
      <div className="settings-row">
        <div>
          <strong>Download folder</strong>
          <span className="folder-path">{s.downloadDir}</span>
        </div>
        <button
          className="secondary small"
          onClick={() => act("downloadFolder")}
        >
          Change
        </button>
      </div>
      <div className="settings-row">
        <div>
          <strong>Simultaneous downloads</strong>
          <span>Keep bandwidth available for playback.</span>
        </div>
        <select
          aria-label="Simultaneous downloads"
          value={s.concurrency}
          onChange={(e) => update({ concurrency: Number(e.target.value) })}
        >
          {[1, 2, 3, 4].map((n) => (
            <option key={n} value={n}>
              {n} at a time
            </option>
          ))}
        </select>
      </div>
      <div className="settings-row">
        <div>
          <strong>Speed limit per download</strong>
          <span>Useful while working or on a shared connection.</span>
        </div>
        <select
          aria-label="Download speed limit"
          value={s.speedLimit}
          onChange={(e) => update({ speedLimit: Number(e.target.value) })}
        >
          {[
            [0, "Unlimited"],
            [256, "256 KB/s"],
            [1024, "1 MB/s"],
            [4096, "4 MB/s"],
          ].map(([v, label]) => (
            <option value={v} key={v}>
              {label}
            </option>
          ))}
        </select>
      </div>
      <Section title="Desktop" />
      <Switch
        label="Keep playing in the tray"
        description="Closing the window hides it. Use Quit Melo in the tray to exit."
        value={s.closeToTray}
        change={(v) => update({ closeToTray: v })}
      />
      <Switch
        label="Global media keys"
        description="Let Melo handle Play/Pause and skip keys while another app has focus."
        value={s.globalKeys}
        change={(v) => update({ globalKeys: v })}
      />
      <div className="settings-row">
        <div>
          <strong>Library backup</strong>
          <span>
            Export playlists, favourites, listening history and preferences.
          </span>
        </div>
        <button className="secondary small" onClick={() => act("backup")}>
          <FloppyDiskIcon />
          Save backup
        </button>
      </div>
      <Section title="Melo for Windows" />
      <p className="muted about">
        Version 0.8.0 · Independent music player.
        <br />
        Music availability depends on its source. Your library, listening
        insights and preferences stay on this computer.
      </p>
    </>
  );
}
function Switch({ label, description, value, change }) {
  return (
    <div className="settings-row">
      <div>
        <strong>{label}</strong>
        <span>{description}</span>
      </div>
      <button
        role="switch"
        aria-label={label}
        aria-checked={!!value}
        className={"switch " + (value ? "on" : "")}
        onClick={() => change(!value)}
      >
        <span />
      </button>
    </div>
  );
}
function RangeSetting({
  label,
  description,
  value,
  min,
  max,
  step = 1,
  unit,
  change,
}) {
  return (
    <div className="settings-row">
      <div>
        <strong>{label}</strong>
        <span>{description}</span>
      </div>
      <div className="range-setting">
        <input
          aria-label={label}
          type="range"
          min={min}
          max={max}
          step={step}
          value={value}
          onChange={(e) => change(Number(e.target.value))}
        />
        <output>
          {Number(value.toFixed(2))}
          {unit}
        </output>
      </div>
    </div>
  );
}
function LyricsPage({ track, call, notice }) {
  const [document, setDocument] = useState(null),
    [position, setPosition] = useState(0),
    [busy, setBusy] = useState(false),
    [offset, setOffset] = useState(0),
    active = useRef();
  useEffect(() => {
    setDocument(null);
    setOffset(0);
    if (!track) return;
    let live = true;
    setBusy(true);
    call("lyrics", { id: track.id })
      .then((value) => {
        if (live) setDocument(value);
      })
      .catch(() => {})
      .finally(() => {
        if (live) setBusy(false);
      });
    return () => {
      live = false;
    };
  }, [track?.id]);
  useEffect(() => {
    const handler = (e) => setPosition(e.detail);
    window.addEventListener("melo:progress", handler);
    return () => window.removeEventListener("melo:progress", handler);
  }, []);
  let index = -1;
  document?.lines?.forEach((line, i) => {
    if (line.time <= position + offset) index = i;
  });
  useEffect(() => {
    active.current?.scrollIntoView({
      behavior: matchMedia("(prefers-reduced-motion: reduce)").matches
        ? "instant"
        : "smooth",
      block: "center",
    });
  }, [index]);
  if (!track)
    return (
      <Empty
        icon={MicrophoneStageIcon}
        title="Lyrics follow the music"
        text="Play a song, then open lyrics here."
      />
    );
  return (
    <>
      <div className="eyebrow">LYRICS</div>
      <div className="page-heading">
        <div>
          <h1>{track.title}</h1>
          <p className="muted">{track.artist}</p>
        </div>
        <button
          className="secondary"
          onClick={() =>
            call("importLyrics", { id: track.id })
              .then((value) => {
                if (value) setDocument(value);
              })
              .catch(() => {})
          }
        >
          <FolderOpenIcon />
          Import lyrics
        </button>
      </div>
      {document?.lines?.length > 0 && (
        <div className="lyrics-offset">
          <span>Timing</span>
          <button onClick={() => setOffset(offset + 0.25)}>Earlier</button>
          <output>
            {offset > 0 ? "+" : ""}
            {offset.toFixed(2)} s
          </output>
          <button onClick={() => setOffset(offset - 0.25)}>Later</button>
        </div>
      )}
      {busy ? (
        <Skeleton />
      ) : document?.lines?.length ? (
        <div className="lyrics-lines">
          {document.lines.map((line, i) => (
            <button
              ref={i === index ? active : null}
              className={i === index ? "current" : ""}
              key={i}
              onClick={() =>
                window.dispatchEvent(
                  new CustomEvent("melo:seek", {
                    detail: { absolute: line.time - offset },
                  }),
                )
              }
            >
              {line.text || "♪"}
            </button>
          ))}
        </div>
      ) : document?.plain ? (
        <pre className="plain-lyrics">{document.plain}</pre>
      ) : (
        <Empty
          icon={MicrophoneStageIcon}
          title="No matching lyrics yet"
          text="Import an LRC or text file to keep lyrics with this recording."
        />
      )}
    </>
  );
}
function Modal({ modal, close, playlists, create, act }) {
  const [name, setName] = useState(modal.playlist?.name || "");
  const surface = useRef();
  useEffect(() => {
    const previous = document.activeElement;
    const root = surface.current;
    (root.querySelector("input") || root.querySelector("button"))?.focus();
    const trap = (event) => {
      if (event.key !== "Tab") return;
      const controls = [
        ...root.querySelectorAll(
          "button:not(:disabled),input:not(:disabled),select:not(:disabled),[tabindex='0']",
        ),
      ].filter((node) => node.getClientRects().length);
      const first = controls[0],
        last = controls.at(-1);
      if (event.shiftKey && document.activeElement === first) {
        event.preventDefault();
        last?.focus();
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault();
        first?.focus();
      }
    };
    root.addEventListener("keydown", trap);
    return () => {
      root.removeEventListener("keydown", trap);
      if (previous?.isConnected) previous.focus();
    };
  }, []);
  return (
    <div className="modal-backdrop" onClick={close}>
      <section
        ref={surface}
        role="dialog"
        aria-modal="true"
        className="modal"
        onClick={(e) => e.stopPropagation()}
      >
        <IconButton
          label="Close dialog"
          className="modal-close"
          onClick={close}
        >
          <XIcon />
        </IconButton>
        {modal.type === "shortcuts" ? (
          <>
            <h2>At your fingertips</h2>
            {[
              ["Play / pause", "Space"],
              ["Search", "Ctrl K"],
              ["Next song", "Alt →"],
              ["Seek", "← / →"],
              ["Mini-player", "Ctrl M"],
              ["Download current song", "Ctrl Shift D"],
            ].map(([label, key]) => (
              <div className="shortcut-row" key={label}>
                <span>{label}</span>
                <kbd>{key}</kbd>
              </div>
            ))}
          </>
        ) : modal.type === "delete-playlist" ? (
          <>
            <h2>Delete “{modal.playlist.name}”?</h2>
            <p>Its songs stay in your library and favourites.</p>
            <button
              className="primary"
              onClick={() => {
                act("playlist", { op: "delete", id: modal.playlist.id });
                close();
              }}
            >
              Delete playlist
            </button>
          </>
        ) : modal.type === "add-playlist" ? (
          <>
            <h2>Add to playlist</h2>
            {playlists.map((list) => (
              <button
                className="playlist-option"
                key={list.id}
                onClick={() => {
                  act("playlist", { op: "add", id: list.id, ids: modal.ids });
                  close();
                }}
              >
                {list.name}
                <PlusIcon />
              </button>
            ))}
            <form
              onSubmit={(e) => {
                e.preventDefault();
                create(name, modal.ids);
              }}
            >
              <label>
                New playlist name
                <input
                  autoFocus
                  required
                  maxLength={80}
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                />
              </label>
              <button className="primary" type="submit">
                Create and add
              </button>
            </form>
          </>
        ) : (
          <>
            <h2>
              {modal.type === "rename-playlist"
                ? "Rename playlist"
                : "A new playlist"}
            </h2>
            <form
              onSubmit={(e) => {
                e.preventDefault();
                if (modal.type === "rename-playlist") {
                  act("playlist", {
                    op: "rename",
                    id: modal.playlist.id,
                    name,
                  });
                  close();
                } else create(name);
              }}
            >
              <label>
                Playlist name
                <input
                  autoFocus
                  required
                  maxLength={80}
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                  placeholder="Give it a name"
                />
              </label>
              <button className="primary" type="submit">
                {modal.type === "rename-playlist"
                  ? "Save name"
                  : "Create playlist"}
              </button>
            </form>
          </>
        )}
      </section>
    </div>
  );
}
createRoot(document.getElementById("root")).render(<App />);
