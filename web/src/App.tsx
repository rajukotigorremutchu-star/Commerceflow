import { useEffect, useState } from 'react'
import { OrderPage } from './OrderPage'
import { Shop } from './Shop'

function orderIdFromHash(): string | null {
  return /^#\/orders\/([0-9a-f-]{36})$/i.exec(location.hash)?.[1] ?? null
}

export function App() {
  const [orderId, setOrderId] = useState(orderIdFromHash)

  useEffect(() => {
    const update = () => setOrderId(orderIdFromHash())
    window.addEventListener('hashchange', update)
    return () => window.removeEventListener('hashchange', update)
  }, [])

  return (
    <>
      <header>
        <a href="#/">Commerceflow</a>
        <span>Demo: payments are simulated and products are made up</span>
      </header>
      <main>{orderId ? <OrderPage key={orderId} id={orderId} /> : <Shop />}</main>
    </>
  )
}

export function money(cents: number): string {
  return (cents / 100).toLocaleString('en-US', { style: 'currency', currency: 'USD' })
}
