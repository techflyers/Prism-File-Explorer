#!/usr/bin/env bash
set -euo pipefail

# Standalone host unit test for resolve_contained_path extracted directly from
# plugins/latex/build-native.sh (no Tectonic checkout or network access required).

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
BUILD_NATIVE="$SCRIPT_DIR/build-native.sh"
RUSTC_BIN="${RUSTC_BIN:-$(command -v rustc || true)}"
if [ -z "$RUSTC_BIN" ] && [ -x /opt/homebrew/opt/rustup/bin/rustc ]; then
  RUSTC_BIN=/opt/homebrew/opt/rustup/bin/rustc
fi
if [ -z "$RUSTC_BIN" ]; then
  echo "ERROR: rustc not found (set RUSTC_BIN)." >&2
  exit 2
fi

ENOTDIR_VAL="$(python3 -c 'import errno; print(errno.ENOTDIR)')"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

python3 - "$BUILD_NATIVE" "$TMP_DIR/containment_test.rs" "$ENOTDIR_VAL" <<'PY'
import sys
from pathlib import Path

src = Path(sys.argv[1]).read_text()
enotdir = int(sys.argv[3])
start_marker = "pub fn resolve_contained_path("
end_marker = "\nfn make_abspath<"
start = src.find(start_marker)
end = src.find(end_marker, start)
if start == -1 or end == -1:
    raise SystemExit("ERROR: could not extract resolve_contained_path from build-native.sh")

fn_code = src[start:end]

harness = f"""
use std::io;
use std::path::{{Component, Path, PathBuf}};

#[cfg(unix)]
mod libc {{
    pub const ENOTDIR: i32 = {enotdir};
}}

#[derive(Debug, PartialEq, Eq)]
pub enum TectonicIoError {{
    PathForbidden(PathBuf),
}}

pub type Result<T> = std::result::Result<T, TectonicIoError>;

{fn_code}

#[cfg(test)]
mod tests {{
    use super::*;
    use std::fs;
    use std::os::unix::fs::symlink;
    use std::sync::atomic::{{AtomicUsize, Ordering}};

    static COUNTER: AtomicUsize = AtomicUsize::new(0);

    struct TempTree {{
        base: PathBuf,
        root: PathBuf,
        sibling_prefix: PathBuf,
        outside: PathBuf,
    }}

    impl TempTree {{
        fn new() -> Self {{
            let id = COUNTER.fetch_add(1, Ordering::SeqCst);
            let base = std::env::temp_dir().join(format!(
                "prism_resolve_contained_test_{{id}}_{{}}",
                std::process::id()
            ));
            let _ = fs::remove_dir_all(&base);
            let root = base.join("work");
            let sibling_prefix = base.join("work2");
            let outside = base.join("outside");
            fs::create_dir_all(root.join("sub")).unwrap();
            fs::create_dir_all(&sibling_prefix).unwrap();
            fs::create_dir_all(outside.join("nested")).unwrap();
            fs::write(root.join("doc.tex"), "ok").unwrap();
            fs::write(root.join("sub/chapter.tex"), "ok").unwrap();
            fs::write(sibling_prefix.join("secret.tex"), "nope").unwrap();
            fs::write(outside.join("secret.tex"), "nope").unwrap();
            fs::write(outside.join("nested/file.tex"), "nope").unwrap();
            Self {{ base, root, sibling_prefix, outside }}
        }}
    }}

    impl Drop for TempTree {{
        fn drop(&mut self) {{
            let _ = fs::remove_dir_all(&self.base);
        }}
    }}

    #[test]
    fn allows_contained_relative_paths() {{
        let t = TempTree::new();
        assert_eq!(resolve_contained_path(&t.root, Path::new("doc.tex")).unwrap(), t.root.join("doc.tex"));
        assert_eq!(resolve_contained_path(&t.root, Path::new("./sub/chapter.tex")).unwrap(), t.root.join("sub/chapter.tex"));
        assert_eq!(resolve_contained_path(&t.root, Path::new("sub/../doc.tex")).unwrap(), t.root.join("doc.tex"));
        assert_eq!(resolve_contained_path(&t.root, Path::new("new_subdir/new.tex")).unwrap(), t.root.join("new_subdir/new.tex"));
    }}

    #[test]
    fn allows_internal_symlink() {{
        let t = TempTree::new();
        symlink(t.root.join("doc.tex"), t.root.join("alias.tex")).unwrap();
        assert_eq!(resolve_contained_path(&t.root, Path::new("alias.tex")).unwrap(), t.root.join("alias.tex"));
    }}

    #[test]
    fn rejects_absolute_and_parent_escapes() {{
        let t = TempTree::new();
        for p in [
            "/etc/hosts",
            "..",
            "../outside/secret.tex",
            "../work2/secret.tex",
            "sub/../../outside/secret.tex",
            "./../work2/secret.tex",
        ] {{
            assert!(
                resolve_contained_path(&t.root, Path::new(p)).is_err(),
                "expected rejection for {{p}}"
            );
        }}
    }}

    #[test]
    fn rejects_sibling_prefix_symlink() {{
        let t = TempTree::new();
        symlink(t.sibling_prefix.join("secret.tex"), t.root.join("prefix_link.tex")).unwrap();
        symlink(&t.sibling_prefix, t.root.join("prefix_dir")).unwrap();
        assert!(resolve_contained_path(&t.root, Path::new("prefix_link.tex")).is_err());
        assert!(resolve_contained_path(&t.root, Path::new("prefix_dir/secret.tex")).is_err());
        assert!(resolve_contained_path(&t.root, Path::new("prefix_dir/nonexistent.tex")).is_err());
    }}

    #[test]
    fn rejects_escaping_file_and_ancestor_symlinks() {{
        let t = TempTree::new();
        symlink(t.outside.join("secret.tex"), t.root.join("escape_file.tex")).unwrap();
        symlink(&t.outside, t.root.join("escape_dir")).unwrap();
        assert!(resolve_contained_path(&t.root, Path::new("escape_file.tex")).is_err());
        assert!(resolve_contained_path(&t.root, Path::new("escape_dir/secret.tex")).is_err());
        assert!(resolve_contained_path(&t.root, Path::new("escape_dir/nested/file.tex")).is_err());
        assert!(resolve_contained_path(&t.root, Path::new("escape_dir/nested/missing.tex")).is_err());
    }}

    #[test]
    fn rejects_dangling_symlinks() {{
        let t = TempTree::new();
        symlink(t.outside.join("does_not_exist.tex"), t.root.join("dangling_out.tex")).unwrap();
        symlink(t.root.join("missing_inside.tex"), t.root.join("dangling_in.tex")).unwrap();
        symlink(t.outside.join("missing_dir"), t.root.join("dangling_dir")).unwrap();
        assert!(resolve_contained_path(&t.root, Path::new("dangling_out.tex")).is_err());
        assert!(resolve_contained_path(&t.root, Path::new("dangling_in.tex")).is_err());
        assert!(resolve_contained_path(&t.root, Path::new("dangling_dir/child.tex")).is_err());
    }}

    #[test]
    fn handles_dotdot_with_symlink_component() {{
        let t = TempTree::new();
        symlink(&t.outside, t.root.join("escape_dir")).unwrap();
        // Logical normalization collapses escape_dir/.. before filesystem access, leaving doc.tex inside root.
        assert_eq!(resolve_contained_path(&t.root, Path::new("escape_dir/../doc.tex")).unwrap(), t.root.join("doc.tex"));
        // Paths that remain inside escape_dir after normalization are rejected.
        assert!(resolve_contained_path(&t.root, Path::new("escape_dir/a/../b")).is_err());
    }}

    #[test]
    fn allows_regular_file_enotdir_probe() {{
        let t = TempTree::new();
        // Harmless xdvipdfmx probe inside root: doc.tex/subdir fails with ENOTDIR on open.
        assert_eq!(resolve_contained_path(&t.root, Path::new("doc.tex/subdir")).unwrap(), t.root.join("doc.tex/subdir"));
        symlink(t.root.join("doc.tex"), t.root.join("internal_file_link")).unwrap();
        assert_eq!(resolve_contained_path(&t.root, Path::new("internal_file_link/subdir")).unwrap(), t.root.join("internal_file_link/subdir"));
    }}

    #[test]
    fn rejects_enotdir_through_escaping_symlinks() {{
        let t = TempTree::new();
        symlink(t.outside.join("secret.tex"), t.root.join("escape_file_link")).unwrap();
        symlink(&t.outside, t.root.join("escape_dir")).unwrap();
        assert!(resolve_contained_path(&t.root, Path::new("escape_file_link/child")).is_err());
        assert!(resolve_contained_path(&t.root, Path::new("escape_file_link/a/b/c")).is_err());
        assert!(resolve_contained_path(&t.root, Path::new("escape_dir/secret.tex/child")).is_err());
    }}

    #[test]
    fn empty_root_uses_cwd_and_normalizes() {{
        let res = resolve_contained_path(Path::new(""), Path::new("./foo/bar.tex")).unwrap();
        assert_eq!(res, PathBuf::from("foo/bar.tex"));
        assert!(resolve_contained_path(Path::new(""), Path::new("../foo")).is_err());
        assert!(resolve_contained_path(Path::new(""), Path::new("/etc/hosts")).is_err());
    }}
}}
"""

Path(sys.argv[2]).write_text(harness)
PY

"$RUSTC_BIN" --edition 2021 --test "$TMP_DIR/containment_test.rs" -o "$TMP_DIR/containment_test"
"$TMP_DIR/containment_test"
