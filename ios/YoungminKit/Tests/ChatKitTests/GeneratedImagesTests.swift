import Foundation
import Testing
@testable import ChatKit

struct GeneratedImagesTests {
    private let png = Data([137, 80, 78, 71, 13, 10, 26, 10, 0])
    private func item(_ fields: [String: ChatJSON] = [:]) -> ChatJSON {
        var event: ChatJSON = ["type": "imageGeneration", "status": "completed", "id": "exec-1"]
        for (key, value) in fields { event = event.setting(key, value) }
        return event
    }

    @Test func savedImageAttachesWithoutInlineDataAndPersists() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: root) }
        let image = root.appendingPathComponent("exec.png")
        try png.write(to: image)
        let attachment = try #require(try GeneratedImages.attachment(item(["savedPath": .string(image.path), "result": ""]), roots: [root]))
        #expect(attachment.isImage && !attachment.referenceOnly)
        let history = root.appendingPathComponent("chat.json")
        let model = ChatModel(history)
        model.addFiles([attachment])
        let restored = ChatModel(history)
        restored.load()
        #expect(restored.messages.first?.attachments == [attachment])
    }

    @Test func inlineFallbackAndInvalidEvents() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: root) }
        let event = item(["id": "../../escape", "result": .string(png.base64EncodedString())])
        let attachment = try #require(try GeneratedImages.attachment(event, roots: [root]))
        #expect(URL(fileURLWithPath: attachment.path!).deletingLastPathComponent().path == root.resolvingSymlinksInPath().path)
        #expect(try Data(contentsOf: URL(fileURLWithPath: attachment.path!)) == png)
        #expect(try GeneratedImages.attachment(item(["status": "failed"]), roots: [root]) == nil)
        #expect(try GeneratedImages.attachment(item(["status": "in_progress"]), roots: [root]) == nil)
        #expect(try GeneratedImages.attachment(item(["result": "aGVsbG8="]), roots: [root]) == nil)
    }

    @Test func outsideAndSymlinkPathsAreRejected() throws {
        let parent = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        let root = parent.appendingPathComponent("generated_images")
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: parent) }
        let outside = parent.appendingPathComponent("secret.png")
        try png.write(to: outside)
        #expect(try GeneratedImages.attachment(item(["savedPath": .string(outside.path)]), roots: [root]) == nil)
        let link = root.appendingPathComponent("escape.png")
        try FileManager.default.createSymbolicLink(at: link, withDestinationURL: outside)
        #expect(try GeneratedImages.attachment(item(["savedPath": .string(link.path)]), roots: [root]) == nil)
    }

    @Test func imagesAreCopiedIntoTheManagedAttachmentFolder() throws {
        let parent = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        let source = parent.appendingPathComponent("codex/generated_images/session")
        let managed = parent.appendingPathComponent("etl-files/generated_images")
        try FileManager.default.createDirectory(at: source, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: parent) }
        let image = source.appendingPathComponent("exec-1.png")
        try png.write(to: image)
        let roots = [parent.appendingPathComponent("codex/generated_images")]
        let copied = try #require(try GeneratedImages.attachment(item(["savedPath": .string(image.path)]), roots: roots, destination: managed))
        #expect(URL(fileURLWithPath: copied.path!).deletingLastPathComponent().path == managed.resolvingSymlinksInPath().path)
        #expect(try Data(contentsOf: URL(fileURLWithPath: copied.path!)) == png)
        #expect(FileManager.default.fileExists(atPath: image.path))
        let inline = try #require(try GeneratedImages.attachment(item(["id": "exec-2", "result": .string(png.base64EncodedString())]),
                                                             roots: roots, destination: managed))
        #expect(URL(fileURLWithPath: inline.path!).deletingLastPathComponent().path == managed.resolvingSymlinksInPath().path)
    }
}
