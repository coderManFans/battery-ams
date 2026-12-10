/**
 * Shared HTTP transport for the existing Battery AMS service proxies.
 * Keep the server's error message where available.
 */
interface ErrorResponse {
  detail?: string
  message?: string
  error?: string
}

export async function getData<T>(path: string): Promise<T[]> {
  const response = await fetch(path)
  if (!response.ok) {
    throw new Error(path + ' 请求失败：HTTP ' + response.status)
  }
  const payload: { data?: T[] | null } = await response.json()
  return payload.data ?? []
}

export async function postJson(path: string, body: object): Promise<void> {
  const response = await fetch(path, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  })
  if (!response.ok) {
    let detail = 'HTTP ' + response.status
    try {
      const payload: ErrorResponse = await response.json()
      detail = payload.detail || payload.message || payload.error || detail
    } catch {
      // Non-JSON gateway responses retain their HTTP status.
    }
    throw new Error(detail)
  }
}
