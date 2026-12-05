use crate::config::AppConfig;
use crate::minecraft::{download_file, file_sha256, safe_join};
use crate::site::SiteMod;
use futures_util::stream::{self, StreamExt};
use reqwest::Client;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::{HashMap, HashSet};
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;
use std::time::Duration;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CatalogMod {
    pub slug: String,
    pub name: String,
    pub category: String,
    pub desc: String,
    pub default_on: bool,
    pub conflicts: Vec<String>,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct MediaEntry {
    pub name: String,
    pub path: String,
    pub size_kb: u64,
}

#[derive(Debug, Clone, Serialize)]
pub struct ShaderItem {
    pub slug: String,
    pub name: String,
    pub desc: String,
    pub tier: String,
}

pub fn shader_catalog() -> Vec<ShaderItem> {
    let s = |slug: &str, name: &str, desc: &str, tier: &str| ShaderItem {
        slug: slug.into(),
        name: name.into(),
        desc: desc.into(),
        tier: tier.into(),
    };
    vec![
        s("makeup-ultra-fast-shaders", "MakeUp - Ultra Fast", "Düşük sistemlerde bile akıcı çalışan hafif shader.", "Hafif"),
        s("complementary-unbound", "Complementary Unbound", "En popüler, net ve gerçekçi su/bulut shader paketi.", "Dengeli"),
        s("complementary-reimagined", "Complementary Reimagined", "Vanilla atmosferini koruyan yüksek kaliteli shader.", "Dengeli"),
        s("bsl-shaders", "BSL Shaders", "Sıcak ışıklandırma ve yumuşak gölgeler.", "Dengeli"),
        s("solas-shader", "Solas Shaders", "Sinematik gökyüzü, aurora ve hacimsel ışık.", "Yüksek"),
        s("sildurs-vibrant-shaders", "Sildur's Vibrant", "Canlı renkler ve dinamik gölgeler.", "Orta"),
    ]
}

pub async fn install_shader(root: &Path, cfg: &AppConfig, slug: &str) -> Result<String, String> {
    let http = Client::builder()
        .timeout(Duration::from_secs(45))
        .user_agent("LumSMP-Launcher/2.0")
        .build()
        .map_err(|e| format!("HTTP hatası: {e}"))?;
    let url = format!("https://api.modrinth.com/v2/project/{slug}/version?loaders=%5B%22iris%22%5D");
    let resp = http.get(&url).send().await.map_err(|e| format!("Modrinth bağlantısı başarısız: {e}"))?;
    if !resp.status().is_success() {
        return Err("Shader paketi Modrinth'te bulunamadı.".into());
    }
    let arr: Vec<Value> = resp.json().await.map_err(|_| "Shader listesi okunamadı.".to_string())?;
    let ver = arr.first().ok_or("Bu shader için uygun sürüm yok.")?;
    let files = ver.get("files").and_then(|v| v.as_array()).ok_or("Shader dosyası bulunamadı.")?;
    let primary = files.iter().find(|f| f.get("primary").and_then(|b| b.as_bool()) == Some(true)).or_else(|| files.first()).ok_or("Dosya yok.")?;
    let fname = primary.get("filename").and_then(|v| v.as_str()).ok_or("Dosya adı yok.")?;
    let furl = primary.get("url").and_then(|v| v.as_str()).ok_or("İndirme linki yok.")?;
    let size = primary.get("size").and_then(|v| v.as_u64());
    let dir = safe_join(root, "shaderpacks")?;
    fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    let target = safe_join(&dir, fname)?;
    download_file(&http, cfg, furl, &target, None, None, size, None).await?;
    Ok(fname.to_string())
}

pub fn read_screenshot_data_url(root: &Path, name: &str) -> Result<String, String> {
    use base64::engine::general_purpose::STANDARD;
    use base64::Engine;
    let target = safe_join(root, &format!("screenshots/{name}"))?;
    let bytes = fs::read(&target).map_err(|e| format!("Görüntü okunamadı: {e}"))?;
    if bytes.len() > 8 * 1024 * 1024 {
        return Err("Dosya çok büyük.".into());
    }
    let mime = if name.to_lowercase().ends_with(".jpg") || name.to_lowercase().ends_with(".jpeg") {
        "image/jpeg"
    } else {
        "image/png"
    };
    Ok(format!("data:{mime};base64,{}", STANDARD.encode(bytes)))
}

pub fn delete_media_file(root: &Path, sub: &str, name: &str) -> Result<(), String> {
    if !matches!(sub, "shaderpacks" | "screenshots" | "resourcepacks") {
        return Err("İzin verilmeyen klasör.".into());
    }
    let target = safe_join(root, &format!("{sub}/{name}"))?;
    if target.is_file() {
        fs::remove_file(&target).map_err(|e| format!("Silinemedi: {e}"))?;
    }
    Ok(())
}

pub fn resourcepack_catalog() -> Vec<ShaderItem> {
    let s = |slug: &str, name: &str, desc: &str, tier: &str| ShaderItem {
        slug: slug.into(),
        name: name.into(),
        desc: desc.into(),
        tier: tier.into(),
    };
    vec![
        s("faithful-32x", "Faithful 32x", "Klasik Minecraft dokularının 2 kat daha keskin HD hali.", "HD 32x"),
        s("fresh-animations", "Fresh Animations", "Yaratıklara akıcı yüz ifadeleri ve yürüyüş animasyonları.", "Animasyon"),
        s("bare-bones", "Bare Bones", "Minecraft fragmanlarındaki sade ve yüksek FPS'li görünüm.", "FPS"),
        s("default-dark-mode", "Default Dark Mode", "Envanter ve tüm oyun menülerini koyu temaya çevirir.", "Arayüz"),
        s("visual-ores", "Glowing / Visual Ores", "Madenleri karanlıkta kolayca fark etmeni sağlar.", "Survival"),
        s("low-on-fire", "Low On Fire", "Yanarken ekranı kaplayan alev yüksekliğini azaltır.", "PvP"),
    ]
}

pub async fn install_resourcepack(root: &Path, cfg: &AppConfig, slug: &str) -> Result<String, String> {
    let http = Client::builder()
        .timeout(Duration::from_secs(45))
        .user_agent("LumSMP-Launcher/2.3")
        .build()
        .map_err(|e| format!("HTTP hatası: {e}"))?;
    let url = format!("https://api.modrinth.com/v2/project/{slug}/version");
    let resp = http.get(&url).send().await.map_err(|e| format!("Modrinth bağlantısı başarısız: {e}"))?;
    if !resp.status().is_success() {
        return Err("Kaynak paketi Modrinth'te bulunamadı.".into());
    }
    let arr: Vec<Value> = resp.json().await.map_err(|_| "Paket listesi okunamadı.".to_string())?;
    let ver = arr.first().ok_or("Bu paket için uygun sürüm yok.")?;
    let files = ver.get("files").and_then(|v| v.as_array()).ok_or("Paket dosyası bulunamadı.")?;
    let primary = files.iter().find(|f| f.get("primary").and_then(|b| b.as_bool()) == Some(true)).or_else(|| files.first()).ok_or("Dosya yok.")?;
    let fname = primary.get("filename").and_then(|v| v.as_str()).ok_or("Dosya adı yok.")?;
    let furl = primary.get("url").and_then(|v| v.as_str()).ok_or("İndirme linki yok.")?;
    let size = primary.get("size").and_then(|v| v.as_u64());
    let dir = safe_join(root, "resourcepacks")?;
    fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    let target = safe_join(&dir, fname)?;
    download_file(&http, cfg, furl, &target, None, None, size, None).await?;
    Ok(fname.to_string())
}

fn copy_dir_recursive(src: &Path, dst: &Path, count: &mut usize) -> Result<(), String> {
    if !src.exists() { return Ok(()); }
    fs::create_dir_all(dst).map_err(|e| e.to_string())?;
    for entry in fs::read_dir(src).map_err(|e| e.to_string())?.flatten() {
        let p = entry.path();
        let target = dst.join(entry.file_name());
        if p.is_dir() {
            copy_dir_recursive(&p, &target, count)?;
        } else if p.is_file() {
            fs::copy(&p, &target).map_err(|e| e.to_string())?;
            *count += 1;
        }
    }
    Ok(())
}

pub fn backup_user_data(root: &Path) -> Result<(String, usize), String> {
    let stamp = chrono::Local::now().format("%Y%m%d-%H%M%S").to_string();
    let folder_name = format!("yedek-{stamp}");
    let dest = safe_join(root, &format!("lumsmp-backups/{folder_name}"))?;
    fs::create_dir_all(&dest).map_err(|e| format!("Yedek klasörü oluşturulamadı: {e}"))?;
    let mut count = 0usize;
    for rel in ["options.txt", "config/lumsmp-client.properties"] {
        let src = safe_join(root, rel)?;
        if src.is_file() {
            let dst = dest.join(rel.replace('/', "_"));
            if fs::copy(&src, &dst).is_ok() { count += 1; }
        }
    }
    for dir_rel in ["xaero", "XaeroWaypoints", "XaeroWorldMap"] {
        let src = safe_join(root, dir_rel)?;
        if src.is_dir() {
            let _ = copy_dir_recursive(&src, &dest.join(dir_rel), &mut count);
        }
    }
    Ok((folder_name, count))
}

pub fn read_game_log_tail(root: &Path) -> String {
    let path = root.join("logs").join("launcher-game.log");
    let Ok(text) = fs::read_to_string(&path) else {
        return "Henüz oyun kaydı yok. Oyunu başlattığında loglar burada canlı görünür.".into();
    };
    let lines: Vec<&str> = text.lines().collect();
    let start = lines.len().saturating_sub(140);
    lines[start..].join("\n")
}

pub fn catalog() -> Vec<CatalogMod> {
    let m = |slug: &str, name: &str, category: &str, desc: &str, default_on: bool, conflicts: &[&str]| CatalogMod {
        slug: slug.into(),
        name: name.into(),
        category: category.into(),
        desc: desc.into(),
        default_on,
        conflicts: conflicts.iter().map(|s| s.to_string()).collect(),
    };
    vec![
        m("sodium", "Sodium", "performance", "FPS'i katlayan modern render motoru.", true, &[]),
        m("lithium", "Lithium", "performance", "Oyun mantığını hızlandırır, takılmaları azaltır.", true, &[]),
        m("ferrite-core", "FerriteCore", "performance", "RAM kullanımını ciddi ölçüde düşürür.", true, &[]),
        m("entityculling", "Entity Culling", "performance", "Görünmeyen varlıkları ve sandıkları çizmez.", true, &[]),
        m("immediatelyfast", "ImmediatelyFast", "performance", "Arayüz, yazı ve harita çizimini hızlandırır.", true, &[]),
        m("krypton", "Krypton", "performance", "Ağ kodunu hızlandırır, gecikmeyi azaltır.", true, &[]),
        m("moreculling", "More Culling", "performance", "Yaprak ve blok yüzlerini akıllıca gizler.", false, &["cull-leaves"]),
        m("dynamic-fps", "Dynamic FPS", "performance", "Arka plandayken FPS'i düşürüp PC'yi rahatlatır.", false, &[]),
        m("sodium-extra", "Sodium Extra", "performance", "Parçacık, animasyon ve FPS göstergesi ayarları.", false, &[]),
        m("reeses-sodium-options", "Reese's Sodium Options", "performance", "Sodium ayar ekranını sekmeli ve düzenli yapar.", false, &[]),
        m("iris", "Iris Shaders", "visual", "Shader paketleri (BSL, Complementary) desteği.", false, &[]),
        m("continuity", "Continuity", "visual", "Cam ve kitaplıkta bağlantılı dokular.", false, &[]),
        m("lambdynamiclights", "LambDynamicLights", "visual", "Elindeki meşale etrafı aydınlatır.", false, &[]),
        m("3dskinlayers", "3D Skin Layers", "visual", "Skin dış katmanını 3 boyutlu gösterir.", false, &[]),
        m("bobby", "Bobby", "visual", "Sunucu görüş sınırından uzağı da gösterir.", false, &[]),
        m("visuality", "Visuality", "visual", "Kristal parıltısı ve su damlası parçacıkları.", false, &[]),
        m("cubes-without-borders", "Cubes Without Borders", "visual", "Kenarlıksız tam ekran, anında Alt-Tab.", false, &[]),
        m("not-enough-animations", "Not Enough Animations", "animation", "Harita tutma, yeme, merdiven animasyonları.", false, &[]),
        m("xaeros-minimap", "Xaero's Minimap", "info", "Köşede mini harita ve yol noktaları.", false, &["journeymap"]),
        m("xaeros-world-map", "Xaero's World Map", "info", "M tuşuyla tam ekran dünya haritası.", false, &["journeymap"]),
        m("jade", "Jade", "info", "Baktığın bloğun ve yaratığın bilgisi.", false, &[]),
        m("appleskin", "AppleSkin", "info", "Yemeklerin doyuruculuk ve doygunluk bilgisi.", false, &[]),
        m("jei", "Just Enough Items", "info", "Tüm eşya ve tarifler envanterde.", false, &["rei"]),
        m("shulkerboxtooltip", "Shulker Box Tooltip", "info", "Shulker kutusunun içini açmadan gösterir.", false, &[]),
        m("chat-heads", "Chat Heads", "info", "Sohbette oyuncu kafalarını gösterir.", false, &[]),
        m("modmenu", "Mod Menu", "utility", "Oyun içinden modları görüp ayarlarını aç.", true, &[]),
        m("mouse-tweaks", "Mouse Tweaks", "utility", "Envanterde sürükleyerek hızlı eşya taşıma.", false, &[]),
        m("zoomify", "Zoomify", "utility", "Akıcı yakınlaştırma (Zoom) özelliği.", false, &[]),
    ]
}

/// Çözülen mod listesi + `incomplete`: bir mod geçici bir hatayla çözülemediyse true (listeye güvenilmemeli).
/// slug -> bu modla birlikte çalışmayan katalog modlarının slug'ları (iki yönlü).
pub type ConflictMap = HashMap<String, Vec<String>>;

#[derive(Serialize, Deserialize)]
struct ConflictCache {
    mc: String,
    time: u64,
    map: ConflictMap,
}

const CONFLICT_CACHE_SECONDS: u64 = 24 * 3600;

fn now_seconds() -> u64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0)
}

/// Çiftleri iki yönlü hale getirir; kataloğda olmayan ya da kendiyle çakışan çiftleri atar.
fn symmetric(pairs: impl IntoIterator<Item = (String, String)>, known: &HashSet<String>) -> ConflictMap {
    let mut map: HashMap<String, std::collections::BTreeSet<String>> = HashMap::new();
    for (a, b) in pairs {
        if a == b || !known.contains(&a) || !known.contains(&b) {
            continue;
        }
        map.entry(a.clone()).or_default().insert(b.clone());
        map.entry(b).or_default().insert(a);
    }
    map.into_iter().map(|(k, v)| (k, v.into_iter().collect())).collect()
}

/// Seçili modlar arasında önce seçilen kazanır: kendinden öncekilerden biriyle çakışan mod düşer.
/// Döndürülen ikili: (tutulanlar, [(düşen, onu düşüren)]).
pub fn drop_conflicting(selected: &[String], conflicts: &ConflictMap) -> (Vec<String>, Vec<(String, String)>) {
    let mut kept: Vec<String> = Vec::new();
    let mut dropped: Vec<(String, String)> = Vec::new();
    for slug in selected {
        let blocker = conflicts
            .get(slug)
            .and_then(|list| kept.iter().find(|k| list.contains(*k)))
            .cloned();
        match blocker {
            Some(by) => dropped.push((slug.clone(), by)),
            None => kept.push(slug.clone()),
        }
    }
    (kept, dropped)
}

fn read_conflict_cache(path: &Path, mc_version: &str) -> Option<ConflictMap> {
    let cache: ConflictCache = serde_json::from_str(&fs::read_to_string(path).ok()?).ok()?;
    let fresh = now_seconds().saturating_sub(cache.time) < CONFLICT_CACHE_SECONDS;
    (cache.mc == mc_version && fresh).then_some(cache.map)
}

/// Modrinth'in "incompatible" bağımlılık bilgisinden, katalogdaki modların birbiriyle çakışmalarını çıkarır.
async fn modrinth_incompatibilities(known: &HashSet<String>, mc_version: &str) -> Result<Vec<(String, String)>, String> {
    let http = Client::builder()
        .timeout(Duration::from_secs(20))
        .user_agent("LumSMP-Launcher/2.0")
        .build()
        .map_err(|e| format!("HTTP hatası: {e}"))?;
    let slugs: Vec<String> = known.iter().cloned().collect();
    let rows: Vec<(String, Option<String>, Vec<String>)> = stream::iter(slugs)
        .map(|slug| {
            let http = http.clone();
            let mc = mc_version.to_string();
            async move {
                let url = format!(
                    "https://api.modrinth.com/v2/project/{slug}/version?loaders=%5B%22fabric%22%5D&game_versions=%5B%22{mc}%22%5D"
                );
                let Ok(resp) = http.get(&url).send().await else { return (slug, None, Vec::new()); };
                if !resp.status().is_success() { return (slug, None, Vec::new()); }
                let Ok(versions) = resp.json::<Vec<Value>>().await else { return (slug, None, Vec::new()); };
                let Some(ver) = versions.first() else { return (slug, None, Vec::new()); };
                let own = ver.get("project_id").and_then(|v| v.as_str()).map(str::to_string);
                let bad: Vec<String> = ver
                    .get("dependencies")
                    .and_then(|v| v.as_array())
                    .map(|deps| {
                        deps.iter()
                            .filter(|d| d.get("dependency_type").and_then(|t| t.as_str()) == Some("incompatible"))
                            .filter_map(|d| d.get("project_id").and_then(|p| p.as_str()).map(str::to_string))
                            .collect()
                    })
                    .unwrap_or_default();
                (slug, own, bad)
            }
        })
        .buffer_unordered(6)
        .collect()
        .await;
    if rows.iter().all(|(_, own, _)| own.is_none()) {
        return Err("Modrinth'e ulaşılamadı.".into());
    }
    let id_to_slug: HashMap<String, String> = rows
        .iter()
        .filter_map(|(slug, own, _)| own.clone().map(|id| (id, slug.clone())))
        .collect();
    let mut pairs = Vec::new();
    for (slug, _, bad) in &rows {
        for id in bad {
            if let Some(other) = id_to_slug.get(id) {
                pairs.push((slug.clone(), other.clone()));
            }
        }
    }
    Ok(pairs)
}

/// Katalogdaki uyumsuz mod çiftleri: elle yazılmış liste + Modrinth'in "incompatible" bilgisi.
/// Sonuç 24 saat önbelleğe alınır; Modrinth'e ulaşılamazsa yalnızca elle yazılan liste döner.
pub async fn detect_conflicts(root: &Path, mc_version: &str) -> ConflictMap {
    let cat = catalog();
    let known: HashSet<String> = cat.iter().map(|m| m.slug.clone()).collect();
    let cache_path = root.join("lumsmp-conflicts.json");
    if let Some(map) = read_conflict_cache(&cache_path, mc_version) {
        return map;
    }
    let mut pairs: Vec<(String, String)> = cat
        .iter()
        .flat_map(|m| m.conflicts.iter().map(move |c| (m.slug.clone(), c.clone())))
        .collect();
    let online = modrinth_incompatibilities(&known, mc_version).await;
    let reached = online.is_ok();
    if let Ok(found) = online {
        pairs.extend(found);
    }
    let map = symmetric(pairs, &known);
    if reached {
        let cache = ConflictCache { mc: mc_version.to_string(), time: now_seconds(), map: map.clone() };
        if let Ok(text) = serde_json::to_string(&cache) {
            let _ = fs::create_dir_all(root);
            let _ = fs::write(&cache_path, text);
        }
    }
    map
}

/// Kuyruk ögesi: ya "bu proje icin mc_version'a uygun en yeni surumu al" (Slug) ya da
/// bagimli bir modun ACIKCA istedigi tam surum (Pinned).
enum ResolveTarget {
    Slug(String),
    Pinned { project_id: String, version_id: String },
}

/// Bir proje icin hangi turden surum secildigini izler: Pinned, Slug'dan daha guclu kabul edilir.
/// Sodium'u kullanicinin direkt sectigi "en yeni surum" (Slug) ile Reese's Sodium Options/Sodium
/// Extra gibi bagimli modlarin istedigi tam surum (Pinned) ayni kuyrukta yarisirsa, hangisinin
/// ONCE islendigi kuyruk sirasina (LIFO + secim sirasina) bagliydi; bu da "Incompatible mods
/// found!" hatasina yol aciyordu. Artik Pinned, hangi sirada gelirse gelsin onceki Slug
/// cozumunun uzerine yazar; bir proje Pinned'e kilitlendikten sonra baska Slug/Pinned istegi yok
/// sayilir.
#[derive(PartialEq, Eq, Clone, Copy)]
enum ResolvedKind {
    Slug,
    Pinned,
}

async fn resolve_modrinth(http: &Client, slugs: &[String], mc_version: &str) -> Result<(Vec<(String, String, u64)>, bool), String> {
    if slugs.is_empty() {
        return Ok((Vec::new(), false));
    }
    let mut incomplete = false;
    let mut resolved: HashMap<String, (String, String, u64)> = HashMap::new();
    let mut resolved_kind: HashMap<String, ResolvedKind> = HashMap::new();
    let mut fetched_slugs: HashSet<String> = HashSet::new();
    let mut queue: Vec<ResolveTarget> = slugs.iter().cloned().map(ResolveTarget::Slug).collect();

    while let Some(target) = queue.pop() {
        let (ver, kind, dedup_project_hint): (Value, ResolvedKind, Option<&str>) = match &target {
            ResolveTarget::Slug(slug) => {
                if !fetched_slugs.insert(slug.clone()) { continue; }
                let url = format!(
                    "https://api.modrinth.com/v2/project/{slug}/version?loaders=%5B%22fabric%22%5D&game_versions=%5B%22{mc_version}%22%5D"
                );
                let resp = http.get(&url).send().await
                    .map_err(|_| "Seçtiğin modlar Modrinth'ten alınamadı. İnternetini kontrol edip tekrar dene.".to_string())?;
                // Tek bir modun bulunamaması (404/410) ya da geçici hatası (429/5xx) diğerlerini ve oyuna girişi engellemez.
                if !resp.status().is_success() {
                    if !matches!(resp.status().as_u16(), 404 | 410) { incomplete = true; }
                    continue;
                }
                let Ok(arr) = resp.json::<Vec<Value>>().await else { incomplete = true; continue; };
                let Some(ver) = arr.into_iter().next() else { continue; };
                (ver, ResolvedKind::Slug, None)
            }
            ResolveTarget::Pinned { project_id, version_id } => {
                if resolved_kind.get(project_id) == Some(&ResolvedKind::Pinned) { continue; }
                // Bagimli modun ACIKCA istedigi tam surum: mc_version filtresi uygulanmaz, bu zaten
                // o modun kendi uyumlu dedigi tek surum - boylece Sodium/Iris gibi birbirine bagli
                // modlarin "her biri ayri ayri en yeniyi sec" yuzunden birbiriyle uyumsuz cikmasi
                // onlenir (Fabric'in "Incompatible mods found" hatasi).
                let url = format!("https://api.modrinth.com/v2/version/{version_id}");
                let resp = http.get(&url).send().await
                    .map_err(|_| "Seçtiğin modlar Modrinth'ten alınamadı. İnternetini kontrol edip tekrar dene.".to_string())?;
                if !resp.status().is_success() {
                    if !matches!(resp.status().as_u16(), 404 | 410) { incomplete = true; }
                    continue;
                }
                match resp.json::<Value>().await {
                    Ok(v) => (v, ResolvedKind::Pinned, Some(project_id.as_str())),
                    Err(_) => { incomplete = true; continue; }
                }
            }
        };

        // Gercek project_id, Modrinth'in dondurdugu surum nesnesinden gelir (Slug istegi bir
        // slug ya da id ile yapilmis olabilir, ikisi de ayni projeye cikar).
        let project_id = ver.get("project_id").and_then(|v| v.as_str())
            .or(dedup_project_hint)
            .map(str::to_string);
        let Some(project_id) = project_id else { continue; };

        // Bu proje icin zaten Pinned bir surum kilitliyse, bu Slug ("en yeni") sonucunu yok say.
        if kind == ResolvedKind::Slug && resolved_kind.get(&project_id) == Some(&ResolvedKind::Pinned) {
            continue;
        }

        if let Some(files) = ver.get("files").and_then(|v| v.as_array()) {
            let primary = files.iter().find(|f| f.get("primary").and_then(|b| b.as_bool()) == Some(true)).or_else(|| files.first());
            if let Some(f) = primary {
                if let (Some(fname), Some(furl)) = (f.get("filename").and_then(|v| v.as_str()), f.get("url").and_then(|v| v.as_str())) {
                    let size = f.get("size").and_then(|v| v.as_u64()).unwrap_or(0);
                    resolved.insert(project_id.clone(), (fname.to_string(), furl.to_string(), size));
                    resolved_kind.insert(project_id.clone(), kind);
                }
            }
        }
        if let Some(deps) = ver.get("dependencies").and_then(|v| v.as_array()) {
            for dep in deps {
                if dep.get("dependency_type").and_then(|v| v.as_str()) != Some("required") { continue; }
                let Some(pid) = dep.get("project_id").and_then(|v| v.as_str()) else { continue; };
                if resolved_kind.get(pid) == Some(&ResolvedKind::Pinned) { continue; }
                match dep.get("version_id").and_then(|v| v.as_str()) {
                    Some(vid) => queue.push(ResolveTarget::Pinned { project_id: pid.to_string(), version_id: vid.to_string() }),
                    None => queue.push(ResolveTarget::Slug(pid.to_string())),
                }
            }
        }
    }
    Ok((resolved.into_values().collect(), incomplete))
}

/// Atlanan seçmeli modları günlüğe yazar (logs/launcher-mods.log); oyuna girişi engellemez.
fn note_skipped(root: &Path, skipped: &[String]) {
    if skipped.is_empty() { return; }
    let dir = root.join("logs");
    let _ = fs::create_dir_all(&dir);
    let text = skipped.iter().map(|s| format!("atlandi: {s}\n")).collect::<String>();
    let _ = fs::write(dir.join("launcher-mods.log"), text);
}

pub async fn sync_mods<F>(
    root: &Path,
    cfg: &AppConfig,
    required: &[SiteMod],
    bundled_jars: &[PathBuf],
    selected_slugs: &[String],
    mc_version: &str,
    site_token: &str,
    on_progress: F,
) -> Result<(usize, usize), String>
where
    F: Fn(&str, usize, usize) + Send + Sync + 'static,
{
    let http = Client::builder()
        .timeout(Duration::from_secs(45))
        .user_agent("LumSMP-Launcher/2.0")
        .build()
        .map_err(|e| format!("HTTP hatası: {e}"))?;
    let mods_dir = safe_join(root, "mods")?;
    fs::create_dir_all(&mods_dir).map_err(|e| e.to_string())?;
    let progress = Arc::new(on_progress);
    progress("mods", 0, 1);

    let mut wanted: HashSet<String> = HashSet::new();

    // 1. Required site mods (SHA-256 verified)
    for m in required {
        let full_url = if m.url.starts_with("http") {
            m.url.clone()
        } else {
            format!("{}{}", cfg.site_origin, m.url)
        };
        let target = safe_join(&mods_dir, &m.name)?;
        download_file(&http, cfg, &full_url, &target, None, Some(&m.sha256), Some(m.size), Some(site_token)).await?;
        wanted.insert(m.name.to_lowercase());
    }

    // 2. Bundled client mod (lumsmp-client.jar)
    for src in bundled_jars {
        if let Some(name) = src.file_name().and_then(|n| n.to_str()) {
            let target = safe_join(&mods_dir, name)?;
            if file_sha256(&target) != file_sha256(src) {
                fs::copy(src, &target).map_err(|e| format!("Dahili mod kopyalanamadı: {e}"))?;
            }
            wanted.insert(name.to_lowercase());
        }
    }

    // 3. Optional Modrinth mods. Bunlar isteğe bağlıdır: Modrinth'e ulaşılamasa da oyun açılmalı,
    // mevcut modlar olduğu gibi kalmalı.
    let mut skipped: Vec<String> = Vec::new();
    // Uyumsuz iki mod birlikte seçilmişse (eski ayar, elle düzenleme) önce seçilen kalır, diğeri atlanır:
    // ikisi birden yüklenirse oyun açılışta çöker.
    let conflicts = detect_conflicts(root, mc_version).await;
    let (selected_slugs, dropped) = drop_conflicting(selected_slugs, &conflicts);
    for (slug, by) in &dropped {
        skipped.push(format!("{slug}, {by} ile uyumsuz olduğu için yüklenmedi"));
    }
    let (optional, incomplete) = match resolve_modrinth(&http, &selected_slugs, mc_version).await {
        Ok(pair) => pair,
        Err(e) => {
            skipped.push(e);
            note_skipped(root, &skipped);
            progress("mods", 1, 1);
            return Ok((required.len() + bundled_jars.len(), 0));
        }
    };
    // Zorunlu modlarda Fabric API varsa bağımlılık olarak gelen ikinci sürümü kurma.
    let has_api = wanted.iter().any(|name| name.starts_with("fabric-api-"));
    let opt_filtered: Vec<_> = optional
        .into_iter()
        .filter(|(fname, _, _)| !wanted.contains(&fname.to_lowercase()))
        .filter(|(fname, _, _)| !(has_api && fname.to_lowercase().starts_with("fabric-api-")))
        .collect();
    for (fname, _, _) in &opt_filtered {
        wanted.insert(fname.to_lowercase());
    }

    // 4. Clean unauthorized / removed mods from <game>/mods. Modrinth listesi eksikse (geçici hata)
    // temizlik yapılmaz: yoksa kullanıcının seçtiği ama bu sefer çözülemeyen modlar silinirdi.
    if incomplete { skipped.push("Modrinth listesi eksik, mod klasörü temizlenmedi".into()); }
    if let (false, Ok(entries)) = (incomplete, fs::read_dir(&mods_dir)) {
        for entry in entries.flatten() {
            let fname = entry.file_name().to_string_lossy().to_lowercase();
            if !entry.path().is_file() || !wanted.contains(&fname) {
                let _ = if entry.path().is_dir() {
                    fs::remove_dir_all(entry.path())
                } else {
                    fs::remove_file(entry.path())
                };
            }
        }
    }

    // 5. Download optional mods in parallel
    let total = opt_filtered.len().max(1);
    let done = Arc::new(AtomicUsize::new(0));
    let opt_count = opt_filtered.len();
    let mut s = stream::iter(opt_filtered)
        .map(|(fname, url, size)| {
            let http = http.clone();
            let cfg = cfg.clone();
            let dir = mods_dir.clone();
            let done = Arc::clone(&done);
            let prog = Arc::clone(&progress);
            async move {
                let target = safe_join(&dir, &fname)?;
                download_file(&http, &cfg, &url, &target, None, None, if size > 0 { Some(size) } else { None }, None).await?;
                let c = done.fetch_add(1, Ordering::Relaxed) + 1;
                prog("mods", c, total);
                Ok::<(), String>(())
            }
        })
        .buffer_unordered(6);
    while let Some(res) = s.next().await {
        if let Err(e) = res {
            skipped.push(e);   // bir seçmeli mod inmediyse oyun yine de açılır
        }
    }
    note_skipped(root, &skipped);
    progress("mods", 1, 1);
    Ok((required.len() + bundled_jars.len(), opt_count))
}

pub fn list_folder_files(root: &Path, sub: &str, exts: &[&str]) -> Vec<MediaEntry> {
    let Ok(dir) = safe_join(root, sub) else { return Vec::new(); };
    let Ok(entries) = fs::read_dir(dir) else { return Vec::new(); };
    let mut list = Vec::new();
    for e in entries.flatten() {
        let p = e.path();
        if !p.is_file() { continue; }
        let name = e.file_name().to_string_lossy().to_string();
        let lower = name.to_lowercase();
        if !exts.iter().any(|ext| lower.ends_with(ext)) { continue; }
        let size_kb = fs::metadata(&p).map(|m| (m.len() + 1023) / 1024).unwrap_or(0);
        list.push(MediaEntry {
            name,
            path: p.to_string_lossy().to_string(),
            size_kb,
        });
    }
    list.sort_by(|a, b| b.name.cmp(&a.name));
    list
}

#[cfg(test)]
mod conflict_tests {
    use super::*;

    fn known(names: &[&str]) -> HashSet<String> {
        names.iter().map(|s| s.to_string()).collect()
    }

    #[test]
    fn pairs_become_two_sided_and_unknown_mods_are_ignored() {
        let map = symmetric(
            vec![("a".to_string(), "b".to_string()), ("a".to_string(), "zzz".to_string()), ("c".to_string(), "c".to_string())],
            &known(&["a", "b", "c"]),
        );
        assert_eq!(map.get("a"), Some(&vec!["b".to_string()]));
        assert_eq!(map.get("b"), Some(&vec!["a".to_string()]));
        assert!(!map.contains_key("c"));
    }

    #[test]
    fn the_mod_chosen_first_wins() {
        let map = symmetric(vec![("a".to_string(), "b".to_string())], &known(&["a", "b", "c"]));
        let (kept, dropped) = drop_conflicting(&["b".to_string(), "c".to_string(), "a".to_string()], &map);
        assert_eq!(kept, vec!["b".to_string(), "c".to_string()]);
        assert_eq!(dropped, vec![("a".to_string(), "b".to_string())]);
    }

    #[test]
    fn no_conflicts_keeps_everything_in_order() {
        let (kept, dropped) = drop_conflicting(&["x".to_string(), "y".to_string()], &ConflictMap::new());
        assert_eq!(kept, vec!["x".to_string(), "y".to_string()]);
        assert!(dropped.is_empty());
    }
}
