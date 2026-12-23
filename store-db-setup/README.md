# Standalone database setup

The setup application cleans the configured file database before opening a connection. Use
`--store.db.dir=<dedicated-directory>` for each setup run; do not point it at a shared directory.
The default is `./build/data/store-db`. Root, the working directory or its ancestors, the user's
home or its ancestors, the system temporary directory itself, paths containing `..`, and paths
with symlink components are rejected. The directory is created if needed.

For H2 file URLs, only the configured database basename's `.mv.db`, `.trace.db`, `.lock.db`,
`.temp.db`, `.newFile`, and `.tempFile` files are removed. For SQLite file URLs, only the
configured file and its `-journal`, `-wal`, and `-shm` sidecars are removed. The database file
must be directly inside `store.db.dir`; symlink or non-regular candidates are rejected. Other
files and nested directories are left alone. Non-file datasource URLs do not trigger file
cleanup. SQLite URI-style file URLs are not supported for cleanup.

Cleanup requires a filesystem supporting Java secure directory streams, and fails closed if
unavailable. The setup directory must not be modified concurrently or used by another process:
cleanup does not coordinate with other processes, and the database driver subsequently opens its
configured path independently. Close any existing connections before running setup.
