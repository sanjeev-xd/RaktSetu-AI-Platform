"""Windows-only protection for interactive setup and PostgreSQL initdb password files."""
from contextlib import contextmanager
import csv
import ctypes
from ctypes import wintypes
import getpass
import msvcrt
import os
from pathlib import Path
import re
import stat
import subprocess
import sys
from uuid import uuid4
import warnings


PASSWORD_FILE = re.compile(r"init-[0-9a-f]{32}|\.(?:init-[0-9a-f]{32})\.[0-9a-f]{32}\.new")


def read_hidden_password(prompt):
    if not sys.stdin.isatty():
        raise RuntimeError("Hidden password entry requires an interactive terminal.")
    with warnings.catch_warnings():
        warnings.simplefilter("error", getpass.GetPassWarning)
        try:
            return getpass.getpass(prompt)
        except getpass.GetPassWarning as error:
            raise RuntimeError("Hidden password entry is unavailable. Use an interactive Windows terminal.") from error


def _check_regular(path):
    info = path.lstat()
    if not stat.S_ISREG(info.st_mode) or info.st_file_attributes & stat.FILE_ATTRIBUTE_REPARSE_POINT:
        raise RuntimeError(f"Unexpected credential artifact. Review it manually: {path}")


@contextmanager
def _credential_directory(directory):
    directory.mkdir(parents=True, exist_ok=True)
    if directory.lstat().st_file_attributes & stat.FILE_ATTRIBUTE_REPARSE_POINT:
        raise RuntimeError("The credential directory must not be a reparse point.")
    lock_path = directory / ".initdb-credentials.lock"
    if lock_path.exists() or lock_path.is_symlink():
        _check_regular(lock_path)
    with lock_path.open("a+b") as lock:
        lock.seek(0)
        try:
            msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        except OSError as error:
            raise RuntimeError("Another PostgreSQL initialization is using the credential directory.") from error
        try:
            yield
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


def _remove_stale(directory):
    for path in directory.iterdir():
        if PASSWORD_FILE.fullmatch(path.name):
            _check_regular(path)
            path.unlink()


def remove_stale_password_files(directory):
    with _credential_directory(directory):
        _remove_stale(directory)


class _SecurityAttributes(ctypes.Structure):
    _fields_ = [("length", wintypes.DWORD), ("descriptor", ctypes.c_void_p),
                ("inherit_handle", wintypes.BOOL)]


@contextmanager
def _private_file(path, content):
    whoami = Path(os.environ["SystemRoot"]) / "System32/whoami.exe"
    output = subprocess.run([whoami, "/user", "/fo", "csv", "/nh"], capture_output=True,
                            check=True, text=True, errors="replace", timeout=10).stdout
    (account, sid), = csv.reader(output.splitlines())
    if not account or not re.fullmatch(r"S-1-(?:[0-9]+-)*[0-9]+", sid):
        raise RuntimeError("Could not identify the Windows account for credential-file permissions.")

    advapi = ctypes.WinDLL("advapi32", use_last_error=True)
    kernel = ctypes.WinDLL("kernel32", use_last_error=True)
    descriptor = ctypes.c_void_p()
    convert = advapi.ConvertStringSecurityDescriptorToSecurityDescriptorW
    convert.argtypes = [wintypes.LPCWSTR, wintypes.DWORD, ctypes.POINTER(ctypes.c_void_p), ctypes.c_void_p]
    convert.restype = wintypes.BOOL
    kernel.LocalFree.argtypes = [ctypes.c_void_p]
    kernel.LocalFree.restype = ctypes.c_void_p
    kernel.CloseHandle.argtypes = [wintypes.HANDLE]
    create = kernel.CreateFileW
    create.argtypes = [wintypes.LPCWSTR, wintypes.DWORD, wintypes.DWORD, ctypes.POINTER(_SecurityAttributes),
                       wintypes.DWORD, wintypes.DWORD, wintypes.HANDLE]
    create.restype = wintypes.HANDLE

    # A protected DACL grants access to the current Windows identity and SYSTEM at creation.
    if not convert(f"D:P(A;;FA;;;{sid})(A;;FA;;;SY)", 1, ctypes.byref(descriptor), None):
        raise ctypes.WinError(ctypes.get_last_error())
    try:
        attributes = _SecurityAttributes(ctypes.sizeof(_SecurityAttributes), descriptor, False)
        # GENERIC_WRITE, no sharing while writing, CREATE_NEW, FILE_ATTRIBUTE_TEMPORARY.
        handle = create(str(path), 0x40000000, 0, ctypes.byref(attributes), 1, 0x100, None)
        if handle == ctypes.c_void_p(-1).value:
            raise ctypes.WinError(ctypes.get_last_error())
        try:
            try:
                fd = msvcrt.open_osfhandle(handle, os.O_WRONLY | os.O_BINARY)
            except BaseException:
                kernel.CloseHandle(handle)
                raise
            try:
                if os.write(fd, content) != len(content):
                    raise OSError("Could not write the complete initialization credential.")
            finally:
                os.close(fd)
            yield path
        finally:
            path.unlink(missing_ok=True)
    finally:
        kernel.LocalFree(descriptor)


@contextmanager
def initdb_password_file(directory, password):
    with _credential_directory(directory):
        _remove_stale(directory)
        path = directory / ("init-" + uuid4().hex)
        with _private_file(path, (password + "\n").encode("ascii")):
            yield path
