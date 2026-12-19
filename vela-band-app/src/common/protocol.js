/**
 * Protocol & lyric timing helpers for BandLyric (Xiaomi Vela)
 */

export function buildCommand(action, songId) {
  return JSON.stringify({
    type: 'command',
    ts: Date.now(),
    data: {
      action: action,
      songId: songId || ''
    }
  })
}

export function safeParseMessage(raw) {
  try {
    const str = typeof raw === 'string' ? raw : String(raw || '')
    const obj = JSON.parse(str)
    if (!obj || typeof obj.type !== 'string') {
      return null
    }
    return obj
  } catch (e) {
    console.warn('[BandLyric] Invalid JSON message:', e)
    return null
  }
}

/**
 * Binary search for active lyric line index given playback position (ms).
 * Returns -1 if lines is empty or position is before the first line.
 */
export function findActiveLyricIndex(lines, positionMs) {
  if (!lines || lines.length === 0) {
    return -1
  }
  let lo = 0
  let hi = lines.length - 1
  let ans = -1
  while (lo <= hi) {
    const mid = (lo + hi) >> 1
    if (lines[mid].t <= positionMs) {
      ans = mid
      lo = mid + 1
    } else {
      hi = mid - 1
    }
  }
  return ans
}

export function formatTime(ms) {
  const safe = Math.max(0, Math.floor((ms || 0) / 1000))
  const m = Math.floor(safe / 60)
  const s = safe % 60
  return (m < 10 ? '0' : '') + m + ':' + (s < 10 ? '0' : '') + s
}
