import Foundation

/// Imports only completed engine image artifacts, never arbitrary model paths or remote URLs
/// (Kotlin `codex/GeneratedImages.attachment`).
public enum GeneratedImages {
    public static let maxBytes = 12 * 1024 * 1024

    /// [roots] are the engine's `generated_images` folders a `savedPath` may point into.
    /// With [destination], the image is copied into that managed attachment folder so chat
    /// deletion and the normal work-file retention cover it, like other attachment copies.
    public static func attachment(_ item: ChatJSON, roots: [URL], destination: URL? = nil) throws -> Attachment? {
        guard item["type"]?.string == "imageGeneration", item["status"]?.string == "completed" else { return nil }
        let bases = roots.map(canonical)
        if let path = item["savedPath"]?.string, !path.isEmpty {
            let file = canonical(URL(fileURLWithPath: path))
            guard bases.contains(where: { file.path.hasPrefix($0.path + "/") }) else { return nil }
            if let values = try? file.resourceValues(forKeys: [.isRegularFileKey, .fileSizeKey]), values.isRegularFile == true,
               let size = values.fileSize, size > 0, size <= maxBytes,
               let mime = mime(file.pathExtension) {
                guard let destination else {
                    return Attachment(file.lastPathComponent, mime, Int64(size), file.path, referenceOnly: false)
                }
                let target = try target(destination, file.lastPathComponent)
                if target.path != file.path {
                    try Data(contentsOf: file).write(to: target, options: .atomic)
                }
                return Attachment(target.lastPathComponent, mime, Int64(size), target.path, referenceOnly: false)
            }
        }
        // Older engine items have inline Base64 without savedPath. Persist those
        // once so the existing thumbnail/share/history path works on both versions.
        guard let root = destination ?? roots.first, let id = item["id"]?.string, !id.isEmpty,
              let encoded = item["result"]?.string, !encoded.isEmpty, encoded.utf8.count <= 16 * 1024 * 1024,
              let data = Data(base64Encoded: encoded), !data.isEmpty, data.count <= maxBytes else { return nil }
        let ext: String
        if data.starts(with: [137, 80, 78, 71, 13, 10, 26, 10]) { ext = "png" }
        else if data.starts(with: Array("GIF8".utf8)) { ext = "gif" }
        else { return nil }
        let name = String(String(id.prefix(128)).map { $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "-" || $0 == "_") ? $0 : "_" })
        let file = try target(root, name + "." + ext)
        // Atomic write: the thumbnail loader never sees a partial image.
        try data.write(to: file, options: .atomic)
        return Attachment(file.lastPathComponent, mime(ext)!, Int64(data.count), file.path, referenceOnly: false)
    }

    private static func canonical(_ url: URL) -> URL { url.standardizedFileURL.resolvingSymlinksInPath() }

    /// [name] directly inside [directory]; a name that could leave it is refused. The atomic
    /// write replaces an existing entry by rename, so it never writes through a symlink.
    private static func target(_ directory: URL, _ name: String) throws -> URL {
        guard !name.isEmpty, !name.contains("/"), name != ".", name != ".." else { throw CocoaError(.fileWriteInvalidFileName) }
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        return canonical(directory).appendingPathComponent(name)
    }

    private static func mime(_ ext: String) -> String? {
        switch ext.lowercased() {
        case "png": return "image/png"
        case "gif": return "image/gif"
        case "jpg", "jpeg": return "image/jpeg"
        case "webp": return "image/webp"
        default: return nil
        }
    }
}
