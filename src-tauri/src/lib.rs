use serde::Serialize;
use std::{fs, path::PathBuf};

#[derive(Serialize)]
struct Entry {
    name: String,
    path: String,
    is_dir: bool,
    size: String,
}

#[derive(Serialize)]
struct DirectoryListing {
    path: String,
    items: Vec<Entry>,
}

#[tauri::command]
fn list_directory(path: Option<String>) -> Result<DirectoryListing, String> {
    let target = match path {
        Some(value) if !value.trim().is_empty() => PathBuf::from(value),
        _ => std::env::var_os("USERPROFILE").map(PathBuf::from)
            .or_else(|| std::env::var_os("HOME").map(PathBuf::from))
            .ok_or_else(|| "Could not locate the current user's home directory".to_string())?,
    };
    let canonical = fs::canonicalize(&target).map_err(|e| format!("Cannot open {}: {e}", target.display()))?;
    if !canonical.is_dir() { return Err("Selected path is not a directory".into()); }
    let mut items = Vec::new();
    for entry in fs::read_dir(&canonical).map_err(|e| e.to_string())? {
        let entry = entry.map_err(|e| e.to_string())?;
        let metadata = entry.metadata().map_err(|e| e.to_string())?;
        let is_dir = metadata.is_dir();
        let size = if is_dir { "—".to_string() } else { format_bytes(metadata.len()) };
        items.push(Entry {
            name: entry.file_name().to_string_lossy().into_owned(),
            path: entry.path().to_string_lossy().into_owned(),
            is_dir,
            size,
        });
    }
    items.sort_by(|a,b| b.is_dir.cmp(&a.is_dir).then_with(|| a.name.to_lowercase().cmp(&b.name.to_lowercase())));
    Ok(DirectoryListing { path: canonical.to_string_lossy().into_owned(), items })
}

fn format_bytes(bytes: u64) -> String {
    const UNITS: [&str; 4] = ["B","KB","MB","GB"];
    let mut value = bytes as f64;
    let mut unit = 0;
    while value >= 1024.0 && unit < UNITS.len()-1 { value /= 1024.0; unit += 1; }
    format!("{value:.1} {}", UNITS[unit])
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .invoke_handler(tauri::generate_handler![list_directory])
        .run(tauri::generate_context!())
        .expect("error while running LinkShare");
}
