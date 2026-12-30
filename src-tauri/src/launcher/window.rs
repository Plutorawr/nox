//! Windowed full screen for games that can't do it themselves: takes the
//! frame off the game's window and makes it as big as the screen.

use std::mem::size_of;
use windows_sys::Win32::Foundation::{HWND, LPARAM};
use windows_sys::Win32::Graphics::Gdi::{GetMonitorInfoW, MonitorFromWindow, MONITORINFO, MONITOR_DEFAULTTONEAREST};
use windows_sys::Win32::UI::WindowsAndMessaging::{
    EnumWindows, GetClassNameW, GetWindowLongW, GetWindowThreadProcessId, IsWindowVisible, SetWindowLongW, SetWindowPos,
    GWL_STYLE, SWP_FRAMECHANGED, SWP_NOACTIVATE, SWP_NOZORDER, WS_OVERLAPPEDWINDOW, WS_POPUP,
};

struct Search {
    pid: u32,
    found: HWND,
}

unsafe extern "system" fn check(window: HWND, search: LPARAM) -> i32 {
    unsafe {
        let search = &mut *(search as *mut Search);
        let mut pid = 0;
        GetWindowThreadProcessId(window, &mut pid);
        if pid != search.pid || IsWindowVisible(window) == 0 {
            return 1;
        }
        // Minecraft's own window, not an error message from a mod: GLFW, or SDL since 26.4.
        let mut name = [0u16; 32];
        let len = GetClassNameW(window, name.as_mut_ptr(), name.len() as i32).max(0) as usize;
        let name = String::from_utf16_lossy(&name[..len]);
        if name.starts_with("GLFW") || name.starts_with("SDL") {
            search.found = window;
            return 0;
        }
        1
    }
}

/// False while the game has no window yet.
pub fn fill_screen(pid: u32) -> bool {
    let mut search = Search { pid, found: std::ptr::null_mut() };
    unsafe {
        EnumWindows(Some(check), &mut search as *mut Search as LPARAM);
        let window = search.found;
        if window.is_null() {
            return false;
        }
        let mut info: MONITORINFO = std::mem::zeroed();
        info.cbSize = size_of::<MONITORINFO>() as u32;
        if GetMonitorInfoW(MonitorFromWindow(window, MONITOR_DEFAULTTONEAREST), &mut info) != 0 {
            let screen = info.rcMonitor;
            let style = GetWindowLongW(window, GWL_STYLE) as u32;
            SetWindowLongW(window, GWL_STYLE, ((style & !WS_OVERLAPPEDWINDOW) | WS_POPUP) as i32);
            // At exactly the screen's size, graphics drivers take the whole screen over. One row more prevents it.
            let (width, height) = (screen.right - screen.left, screen.bottom - screen.top + 1);
            SetWindowPos(window, std::ptr::null_mut(), screen.left, screen.top, width, height, SWP_FRAMECHANGED | SWP_NOACTIVATE | SWP_NOZORDER);
        }
    }
    true
}
