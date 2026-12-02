//! Nexora launcher: finds the game folder, checks the PC, starts the game through Victory.
//! std only, no crates. Windows is the target; the logic builds elsewhere for checking.

use std::env;
use std::fs;
use std::io::{self, Write};
use std::path::{Path, PathBuf};
use std::process::{Command, ExitCode};

const GAME_EXE: &str = "game_scarlett_master.exe";
const GIB: u64 = 1024 * 1024 * 1024;

#[cfg(windows)]
mod sys {
    #[repr(C)]
    struct MemoryStatusEx {
        length: u32,
        memory_load: u32,
        total_phys: u64,
        avail_phys: u64,
        total_page_file: u64,
        avail_page_file: u64,
        total_virtual: u64,
        avail_virtual: u64,
        avail_extended_virtual: u64,
    }

    #[link(name = "kernel32")]
    extern "system" {
        fn GlobalMemoryStatusEx(buffer: *mut MemoryStatusEx) -> i32;
    }

    /// (physical RAM, commit limit = RAM + page file), in bytes.
    pub fn memory() -> Option<(u64, u64)> {
        let mut m = MemoryStatusEx {
            length: std::mem::size_of::<MemoryStatusEx>() as u32,
            memory_load: 0,
            total_phys: 0,
            avail_phys: 0,
            total_page_file: 0,
            avail_page_file: 0,
            total_virtual: 0,
            avail_virtual: 0,
            avail_extended_virtual: 0,
        };
        let ok = unsafe { GlobalMemoryStatusEx(&mut m) };
        if ok != 0 {
            Some((m.total_phys, m.total_page_file))
        } else {
            None
        }
    }

    pub fn drives() -> Vec<String> {
        ('A'..='Z')
            .map(|c| format!("{c}:\\"))
            .filter(|d| std::path::Path::new(d).exists())
            .collect()
    }
}

#[cfg(not(windows))]
mod sys {
    pub fn memory() -> Option<(u64, u64)> {
        None
    }
    pub fn drives() -> Vec<String> {
        vec!["/".to_string()]
    }
}

struct Options {
    game: Option<PathBuf>,
    dlss: Option<String>,
    fps: u32,
    check_only: bool,
    preload: bool,
    forget: bool,
}

fn usage() {
    println!("Nexora launcher");
    println!("  nexora.exe                 find the game and start it");
    println!("  nexora.exe --game <path>   game folder or {GAME_EXE} (remembered)");
    println!("  nexora.exe --ultra         DLSS ultra performance (lowest picture, fastest)");
    println!("  nexora.exe --dlss <mode>   off | quality | balanced | performance | ultraperformance");
    println!("  nexora.exe --fps <n>       frame cap, default 30 (the title's own rate)");
    println!("  nexora.exe --preload       translate all shaders first (long, once)");
    println!("  nexora.exe --check         only show what would be started");
    println!("  nexora.exe --forget        forget the remembered game folder");
}

fn parse_args() -> Result<Options, String> {
    let mut o = Options { game: None, dlss: None, fps: 30, check_only: false, preload: false, forget: false };
    let mut args = env::args().skip(1);
    while let Some(a) = args.next() {
        match a.as_str() {
            "--game" => o.game = Some(PathBuf::from(args.next().ok_or("--game needs a path")?)),
            "--dlss" => o.dlss = Some(args.next().ok_or("--dlss needs a mode")?),
            "--ultra" => o.dlss = Some("ultraperformance".into()),
            "--fps" => {
                o.fps = args.next().ok_or("--fps needs a number")?.parse().map_err(|_| "--fps must be a number")?;
            }
            "--preload" => o.preload = true,
            "--check" => o.check_only = true,
            "--forget" => o.forget = true,
            "--help" | "-h" | "/?" => {
                usage();
                std::process::exit(0);
            }
            other => return Err(format!("unknown option: {other}")),
        }
    }
    Ok(o)
}

fn config_dir() -> PathBuf {
    let base = env::var_os("LOCALAPPDATA").map(PathBuf::from).unwrap_or_else(|| PathBuf::from("."));
    base.join("nexora")
}

fn saved_game() -> Option<PathBuf> {
    let text = fs::read_to_string(config_dir().join("game.txt")).ok()?;
    let p = PathBuf::from(text.trim());
    if p.is_file() { Some(p) } else { None }
}

fn save_game(p: &Path) {
    let dir = config_dir();
    let _ = fs::create_dir_all(&dir);
    let _ = fs::write(dir.join("game.txt"), p.to_string_lossy().as_bytes());
}

/// `dir` itself, or a folder up to `depth` levels below it, that holds the game exe.
fn find_in(dir: &Path, depth: u32) -> Option<PathBuf> {
    let direct = dir.join(GAME_EXE);
    if direct.is_file() {
        return Some(direct);
    }
    if depth == 0 {
        return None;
    }
    let entries = fs::read_dir(dir).ok()?;
    for e in entries.flatten() {
        let p = e.path();
        if p.is_dir() {
            if let Some(found) = find_in(&p, depth - 1) {
                return Some(found);
            }
        }
    }
    None
}

fn resolve_user_path(p: &Path) -> Option<PathBuf> {
    if p.is_file() {
        return Some(p.to_path_buf());
    }
    if p.is_dir() {
        return find_in(p, 3);
    }
    None
}

fn find_game() -> Option<PathBuf> {
    if let Some(p) = saved_game() {
        return Some(p);
    }
    if let Ok(exe) = env::current_exe() {
        if let Some(dir) = exe.parent() {
            if let Some(f) = find_in(dir, 1) {
                return Some(f);
            }
        }
    }
    if let Ok(cwd) = env::current_dir() {
        if let Some(f) = find_in(&cwd, 1) {
            return Some(f);
        }
    }
    let names = ["Games", "GTA6", "GTAVI", "GTA VI", "GTA 6", "XboxGames", "Game", "Dumps"];
    for drive in sys::drives() {
        for n in names {
            let dir = Path::new(&drive).join(n);
            if dir.is_dir() {
                if let Some(f) = find_in(&dir, 3) {
                    return Some(f);
                }
            }
        }
    }
    None
}

fn find_victory() -> Option<PathBuf> {
    let me = env::current_exe().ok()?;
    let dir = me.parent()?;
    let candidates = [
        dir.join("victory.exe"),
        dir.join("victory").join("victory.exe"),
        dir.join("target").join("release").join("victory.exe"),
        dir.join("..").join("target").join("release").join("victory.exe"),
    ];
    candidates.into_iter().find(|c| c.is_file())
}

fn gpu() -> Option<(String, u64)> {
    let out = Command::new("nvidia-smi")
        .args(["--query-gpu=name,memory.total", "--format=csv,noheader,nounits"])
        .output()
        .ok()?;
    if !out.status.success() {
        return None;
    }
    let text = String::from_utf8_lossy(&out.stdout).to_string();
    let line = text.lines().next()?;
    let mut parts = line.split(',');
    let name = parts.next()?.trim().to_string();
    let mb: u64 = parts.next()?.trim().parse().ok()?;
    Some((name, mb))
}

fn extra_switches() -> Vec<String> {
    let mut v = Vec::new();
    let Ok(me) = env::current_exe() else { return v };
    let Some(dir) = me.parent() else { return v };
    let Ok(text) = fs::read_to_string(dir.join("nexora.txt")) else { return v };
    for line in text.lines() {
        let l = line.trim();
        if l.is_empty() || l.starts_with('#') || !l.contains('=') {
            continue;
        }
        v.push(l.to_string());
    }
    v
}

fn ask(prompt: &str) -> String {
    print!("{prompt}");
    let _ = io::stdout().flush();
    let mut s = String::new();
    let _ = io::stdin().read_line(&mut s);
    s.trim().trim_matches('"').to_string()
}

fn pause_on_error() {
    let _ = ask("\nPress Enter to close...");
}

fn run() -> Result<(), String> {
    let o = parse_args()?;
    if o.forget {
        let _ = fs::remove_file(config_dir().join("game.txt"));
        println!("Forgot the remembered game folder.");
        return Ok(());
    }

    println!("== Nexora ==");

    // 1. The game.
    let game = match &o.game {
        Some(p) => {
            let g = resolve_user_path(p).ok_or_else(|| format!("{GAME_EXE} not found in {}", p.display()))?;
            save_game(&g);
            g
        }
        None => match find_game() {
            Some(g) => {
                save_game(&g);
                g
            }
            None => {
                println!("Game not found automatically.");
                let typed = ask(&format!("Paste the game folder (or the path to {GAME_EXE}): "));
                let g = resolve_user_path(Path::new(&typed)).ok_or_else(|| format!("{GAME_EXE} not found at: {typed}"))?;
                save_game(&g);
                g
            }
        },
    };
    println!("game      {}", game.display());

    // 2. Victory.
    let victory = find_victory().ok_or("victory.exe not found: put nexora.exe in the same folder as victory.exe")?;
    println!("victory   {}", victory.display());

    // 3. The PC.
    let mem = sys::memory();
    if let Some((ram, commit)) = mem {
        println!("RAM       {:.1} GB, commit limit {:.1} GB", ram as f64 / GIB as f64, commit as f64 / GIB as f64);
        if commit < ram + 28 * GIB {
            println!("WARNING   page file too small. Set it to a fixed 32 GB or more on your fastest SSD,");
            println!("          or the world load runs out of memory (Windows: sysdm.cpl > Advanced > Performance).");
        }
        if ram < 15 * GIB {
            println!("WARNING   under 16 GB of RAM: expect heavy paging.");
        }
    }
    let card = gpu();
    let mut dlss = o.dlss.clone();
    match &card {
        Some((name, mb)) => {
            println!("GPU       {name}, {mb} MB");
            let is_rtx = name.to_uppercase().contains("RTX");
            if dlss.is_none() {
                dlss = Some(if is_rtx { "performance".into() } else { "off".into() });
            }
            if !is_rtx {
                println!("NOTE      no DLSS on this card: the title's own upscaler is used.");
            }
            if *mb <= 4096 {
                println!("NOTE      4 GB or less: the forks measured here were 4 GB laptops and 6 GB cards; it may not start.");
            }
        }
        None => {
            println!("GPU       nvidia-smi not found (not an NVIDIA card or no driver)");
            if dlss.is_none() {
                dlss = Some("off".into());
            }
        }
    }
    let dlss = dlss.unwrap_or_else(|| "off".into());

    // 4. The command.
    let mut cmd = Command::new(&victory);
    cmd.arg("play").arg(&game).arg("--series-s").arg("--dlss").arg(&dlss).arg("--fps").arg(o.fps.to_string());
    if o.preload {
        cmd.arg("--preload");
    }
    for s in extra_switches() {
        cmd.arg("--set").arg(s);
    }
    if let Some(dir) = victory.parent() {
        cmd.current_dir(dir);
    }
    println!("profile   Series S, DLSS {dlss}, cap {} fps{}", o.fps, if o.preload { ", shader preload first" } else { "" });
    println!("tip       first start translates shaders: a long black screen with 1-2 fps is normal; use --preload once.");

    if o.check_only {
        println!("\n--check: not starting. Command: {cmd:?}");
        return Ok(());
    }

    println!("\nStarting...\n");
    let status = cmd.status().map_err(|e| format!("could not start victory.exe: {e}"))?;
    if !status.success() {
        return Err(format!("victory.exe ended with {status}"));
    }
    Ok(())
}

fn main() -> ExitCode {
    match run() {
        Ok(()) => ExitCode::SUCCESS,
        Err(e) => {
            eprintln!("\nERROR: {e}");
            pause_on_error();
            ExitCode::FAILURE
        }
    }
}
