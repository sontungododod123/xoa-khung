#import <Foundation/Foundation.h>

/// Chạy `work`; trả về lời báo lỗi nếu hệ thống ném ngoại lệ Objective-C, thứ mà Swift không bắt được.
NSString *_Nullable XKGuard(void (NS_NOESCAPE ^_Nonnull work)(void));
