import { useEffect, useState } from 'react'
import { api, ApiError, type Order, type OrderStatus } from './api'
import { money } from './App'

const POLL_MS = 3000

const label: Record<OrderStatus, string> = {
  PENDING_PAYMENT: 'Waiting for payment',
  PAID: 'Paid',
  PAYMENT_FAILED: 'Payment failed',
}

export function OrderPage({ id }: { id: string }) {
  const [order, setOrder] = useState<Order | null>(null)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    let stopped = false
    let timer: ReturnType<typeof setTimeout>
    async function load() {
      let again = true
      try {
        const latest = await api.order(id)
        if (stopped) return
        setOrder(latest)
        setError(null)
        again = latest.status === 'PENDING_PAYMENT'
      } catch (cause) {
        if (stopped) return
        setError(cause instanceof Error ? cause.message : 'Something went wrong.')
        again = !(cause instanceof ApiError && cause.status >= 400 && cause.status < 500)
      }
      if (again) timer = setTimeout(load, POLL_MS)
    }
    load()
    return () => {
      stopped = true
      clearTimeout(timer)
    }
  }, [id])

  return (
    <section aria-label="Order">
      {error && <p role="alert">{error}</p>}
      {!order && !error && <p>Loading…</p>}
      {order && (
        <>
          <h1>{label[order.status]}</h1>
          <p className="muted">Order {order.id}</p>
          {order.status === 'PENDING_PAYMENT' && (
            <p>The payment answer has not arrived. Your items stay reserved and this page updates by itself, usually within two minutes.</p>
          )}
          {order.status === 'PAYMENT_FAILED' && <p>You were not charged. Your cart is unchanged, so you can try again.</p>}
          {order.items.map((item) => (
            <div className="line" key={item.productId}>
              <span>
                {item.quantity} × {item.name}
              </span>
              <span>{money(item.unitPriceCents * item.quantity)}</span>
            </div>
          ))}
          <p className="line total">
            <span>Total</span>
            <span>{money(order.totalCents)}</span>
          </p>
          <h2>History</h2>
          <ol>
            {order.events.map((event) => (
              <li key={event.at + event.status}>
                {label[event.status]} <span className="muted">{new Date(event.at).toLocaleString()}</span>
              </li>
            ))}
          </ol>
        </>
      )}
      <p>
        <a href="#/">Back to products</a>
      </p>
    </section>
  )
}
