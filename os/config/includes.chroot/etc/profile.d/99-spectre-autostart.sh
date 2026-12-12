# Automatically start Spectre OS Wayland Shell (labwc) on TTY1 login
if [ -z "${WAYLAND_DISPLAY}" ] && [ "$(tty)" = "/dev/tty1" ]; then
  exec labwc
fi
