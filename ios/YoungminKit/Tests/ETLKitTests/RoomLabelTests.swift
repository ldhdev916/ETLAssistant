import Foundation
import Testing
@testable import ETLKit

/// Kotlin TimetableGridLogicTest의 강의실 표시(roomLabel) 부분.
struct RoomLabelTests {
    private func label(_ raw: String?) -> String { TimetableLogic.roomLabel(raw) }

    @Test func roomNamesAreReadableWithoutLosingBuildingSuffix() {
        #expect(label("301-302(무선랜제공)") == "301동 302호")
        #expect(label("43-1-101") == "43-1동 101호")
        #expect(label("테니스장") == "테니스장")
    }

    @Test func branchRoomIsNotMistakenForBuildingSuffix() {
        #expect(label("5-101-2") == "5동 101-2호")
        #expect(label("302-310-7") == "302동 310-7호")
        #expect(label("2-210-A") == "2동 210-A호")
        #expect(label("43-2-B101") == "43-2동 B101호")
        #expect(label("125-1-201-1") == "125-1동 201-1호")
        #expect(label("105-2-1251") == "105-2동 1251호")
        #expect(label("83-B1") == "83동 B1호")
        #expect(label("16-1") == "16-1동")
        #expect(label("71-2-체육관") == "71-2-체육관")
    }

    @Test func roomLabelFallsBackForUnknownShapes() {
        #expect(label(nil) == "등록된 강의실 정보가 없어요")
    }
}
