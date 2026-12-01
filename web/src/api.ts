export interface Product {
  id: number
  sku: string
  name: string
  description: string
  priceCents: number
  available: number
}

export interface Cart {
  cartId: string
  items: { productId: number; name: string; unitPriceCents: number; quantity: number; lineTotalCents: number; available: number }[]
  totalCents: number
  unavailableProductIds: number[]
}

export type OrderStatus = 'PENDING_PAYMENT' | 'PAID' | 'PAYMENT_FAILED'

export interface Order {
  id: string
  status: OrderStatus
  totalCents: number
  items: { productId: number; name: string; unitPriceCents: number; quantity: number }[]
  events: { status: OrderStatus; at: string }[]
}

/** status 0 means no answer arrived at all. */
export class ApiError extends Error {
  readonly status: number
  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

async function call<T>(path: string, init?: RequestInit, alsoOk: number[] = []): Promise<T> {
  let response: Response
  try {
    response = await fetch(path, init)
  } catch {
    throw new ApiError(0, 'Could not reach the server.')
  }
  const body = await response.json().catch(() => null)
  if (!response.ok && !alsoOk.includes(response.status)) {
    throw new ApiError(response.status, body?.detail ?? `Request failed (${response.status}).`)
  }
  if (body === null) throw new ApiError(0, 'The server sent an unreadable answer.')
  return body as T
}

const json = { 'Content-Type': 'application/json' }

export const api = {
  products: () => call<{ items: Product[] }>('/api/products?size=100').then((page) => page.items),
  cart: (cartId: string) => call<Cart>(`/api/carts/${cartId}`),
  setQuantity: (cartId: string, productId: number, quantity: number) =>
    call<Cart>(`/api/carts/${cartId}/items/${productId}`, { method: 'PUT', headers: json, body: JSON.stringify({ quantity }) }),
  removeItem: (cartId: string, productId: number) =>
    call<Cart>(`/api/carts/${cartId}/items/${productId}`, { method: 'DELETE' }),
  // 402 (declined) still carries the order.
  checkout: (cartId: string, attempt: Attempt) =>
    call<Order>(
      '/api/checkout',
      {
        method: 'POST',
        headers: { ...json, 'Idempotency-Key': attempt.key },
        body: JSON.stringify({ cartId, paymentMethod: attempt.method }),
      },
      [402],
    ),
  order: (id: string) => call<Order>(`/api/orders/${id}`),
}

export const paymentMethods = {
  SIMULATED_APPROVE: 'Approve',
  SIMULATED_DECLINE: 'Decline',
  SIMULATED_TIMEOUT: 'Charged, but the answer is lost',
  SIMULATED_TIMEOUT_DECLINE: 'Declined, but the answer is lost',
}

export type PaymentMethod = keyof typeof paymentMethods

/** One purchase attempt. Retrying must reuse the same key and method. */
export interface Attempt {
  key: string
  method: PaymentMethod
}
