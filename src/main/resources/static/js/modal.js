
// MJ RENEW — modal.js
// Logica: abrir/cerrar ventanas modales
// ── MODAL ──────────────────────────────────────────────────────
const Modal = {
    open(id) {
        const m = document.getElementById(id);
        if (m) { m.classList.add('open'); m.setAttribute('aria-hidden', 'false'); document.body.style.overflow = 'hidden'; }
    },
    close(id) {
        const m = document.getElementById(id);
        if (m) {
            m.classList.remove('open');
            m.setAttribute('aria-hidden', 'true');
            document.body.style.overflow = document.querySelector('.modal-overlay.open') ? 'hidden' : '';
        }
    },
    closeAll() {
        document.querySelectorAll('.modal-overlay.open').forEach(m => {
            m.classList.remove('open');
            m.setAttribute('aria-hidden', 'true');
        });
        document.body.style.overflow = '';
    },
};
