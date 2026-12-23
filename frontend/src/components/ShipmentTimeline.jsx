const STEPS = ['PAID', 'SHIPPED', 'IN_TRANSIT', 'DELIVERED'];

export default function ShipmentTimeline({ shipment, isBuyer, onConfirm, confirming }) {
  if (!shipment) return null;
  const current = STEPS.indexOf(shipment.status);
  const confirmable = isBuyer && current > 0 && current < 3;
  return (
    <div className="shipment-box">
      <p className="muted small">Order tracking</p>
      <div className="timeline">
        {STEPS.map((step, i) => (
          <div key={step} className={`timeline-step ${i < current ? 'done' : ''} ${i === current ? 'current' : ''}`}>
            <span className="timeline-dot" />
            <span className="timeline-label">{step.replace('_', ' ').toLowerCase()}</span>
          </div>
        ))}
      </div>
      <p className="muted small">
        Last update: {new Date(shipment.history?.[shipment.history.length - 1]?.at || Date.now()).toLocaleString()}
      </p>
      {confirmable && (
        <button className="ghost small" onClick={onConfirm} disabled={confirming}>
          {confirming ? 'Confirming…' : 'Confirm delivery'}
        </button>
      )}
    </div>
  );
}
