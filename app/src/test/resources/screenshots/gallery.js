(() => {
  'use strict';

  const FILTERS = {
    theme: {
      tabSelector: '.theme-tab',
      tabAttr: 'mode',
      storageKey: 'seshatGalleryTheme',
    },
    device: {
      tabSelector: '.device-tab',
      tabAttr: 'device',
      storageKey: 'seshatGalleryDevice',
    },
  };

  let activeTheme = 'all';
  let activeDevice = 'all';
  let activeShots = [];
  let activeIndex = -1;
  let touchStartX = null;

  const expandAllBtn = document.getElementById('expand-all-sections');
  const collapseAllBtn = document.getElementById('collapse-all-sections');
  const emptyFilterState = document.getElementById('empty-filter-state');
  const resetFiltersBtn = document.getElementById('reset-filters');
  const sectionsRoot = document.getElementById('gallery-sections');
  const lightbox = document.getElementById('lightbox');
  const lightboxStage = lightbox?.querySelector('.lightbox-stage');
  const lightboxImg = document.getElementById('lightbox-img');
  const lightboxCaption = document.getElementById('lightbox-caption');

  function frameMatchesFilters(frame) {
    return (
      Boolean(frame) &&
      (activeTheme === 'all' || frame.dataset.theme === activeTheme) &&
      (activeDevice === 'all' || frame.dataset.device === activeDevice)
    );
  }

  function syncSectionActionButtons() {
    const visibleSections = [...document.querySelectorAll('.journey-section:not([hidden])')];
    const allOpen = visibleSections.length === 0 || visibleSections.every((s) => s.open);
    const allClosed = visibleSections.length === 0 || visibleSections.every((s) => !s.open);
    if (expandAllBtn) expandAllBtn.disabled = allOpen;
    if (collapseAllBtn) collapseAllBtn.disabled = allClosed;
  }

  function setAllSectionsOpen(open) {
    for (const section of document.querySelectorAll('.journey-section:not([hidden])')) {
      section.open = open;
    }
    syncSectionActionButtons();
  }

  function updateFilterVisibility() {
    const sections = [...document.querySelectorAll('.journey-section')];
    let visibleSectionsCount = 0;
    for (const section of sections) {
      let visibleSteps = 0;
      let visibleFrames = 0;
      for (const card of section.querySelectorAll('.step-card')) {
        let matchingCount = 0;
        for (const frame of card.querySelectorAll('.shot-frame')) {
          const matches = frameMatchesFilters(frame);
          frame.hidden = !matches;
          if (matches) matchingCount += 1;
        }
        card.hidden = matchingCount === 0;
        if (matchingCount > 0) {
          visibleSteps += 1;
          visibleFrames += matchingCount;
        }
      }
      const sectionEmpty = visibleSteps === 0;
      section.hidden = sectionEmpty;
      if (!sectionEmpty) visibleSectionsCount += 1;
      const meta = section.querySelector('.section-meta');
      if (meta) {
        const states = visibleSteps === 1 ? '1 state' : `${visibleSteps} states`;
        const shots = visibleFrames === 1 ? '1 PNG' : `${visibleFrames} PNGs`;
        meta.textContent = `${states} · ${shots}`;
      }
    }
    if (emptyFilterState) {
      emptyFilterState.hidden = sections.length === 0 || visibleSectionsCount > 0;
    }
    syncSectionActionButtons();
  }

  function setFilter(kind, value) {
    const cfg = FILTERS[kind];
    if (kind === 'theme') activeTheme = value;
    if (kind === 'device') activeDevice = value;
    for (const btn of document.querySelectorAll(cfg.tabSelector)) {
      const isActive = btn.dataset[cfg.tabAttr] === value;
      btn.classList.toggle('active', isActive);
      btn.setAttribute('aria-pressed', String(isActive));
    }
    updateFilterVisibility();
    try {
      sessionStorage.setItem(cfg.storageKey, value);
    } catch {
      // Ignore storage errors in private/restricted contexts.
    }
  }

  function openSectionForHash(hash) {
    if (!hash || hash.length < 2) return;
    const target = document.getElementById(hash.slice(1));
    const section = target?.matches('.journey-section') ? target : target?.closest('.journey-section');
    if (section && !section.open) {
      section.open = true;
      syncSectionActionButtons();
    }
  }

  function renderLightbox() {
    if (activeIndex < 0 || activeIndex >= activeShots.length) return;
    const img = activeShots[activeIndex];
    lightboxImg.src = img.getAttribute('src');
    lightboxCaption.textContent = `${activeIndex + 1} / ${activeShots.length} · ${img.dataset.caption || ''}`;
  }

  function cleanupLightbox() {
    lightboxImg.removeAttribute('src');
  }

  function openLightboxFor(imgEl) {
    if (!lightbox) return;
    activeShots = [...document.querySelectorAll('.shot-img')].filter((img) => {
      const frame = img.closest('.shot-frame');
      const section = img.closest('.journey-section');
      return frame && !frame.hidden && (!section || (section.open && !section.hidden));
    });
    activeIndex = activeShots.indexOf(imgEl);
    if (activeIndex < 0) return;
    renderLightbox();
    if (!lightbox.open) lightbox.showModal();
  }

  function stepLightbox(delta) {
    if (!activeShots.length) return;
    activeIndex = (activeIndex + delta + activeShots.length) % activeShots.length;
    renderLightbox();
  }

  function closeLightbox() {
    if (lightbox?.open) lightbox.close();
  }

  document.querySelector('.theme-tabs')?.addEventListener('click', (e) => {
    const btn = e.target.closest('.theme-tab');
    if (btn) setFilter('theme', btn.dataset.mode);
  });

  document.querySelector('.device-tabs')?.addEventListener('click', (e) => {
    const btn = e.target.closest('.device-tab');
    if (btn) setFilter('device', btn.dataset.device);
  });

  expandAllBtn?.addEventListener('click', () => setAllSectionsOpen(true));
  collapseAllBtn?.addEventListener('click', () => setAllSectionsOpen(false));
  resetFiltersBtn?.addEventListener('click', () => {
    setFilter('theme', 'all');
    setFilter('device', 'all');
  });

  document.addEventListener('toggle', (event) => {
    if (event.target?.matches('.journey-section')) syncSectionActionButtons();
  }, true);

  sectionsRoot?.addEventListener('click', (e) => {
    const img = e.target.closest('.shot-img');
    if (img) openLightboxFor(img);
  });

  window.addEventListener('hashchange', () => openSectionForHash(location.hash));

  lightbox?.addEventListener('close', cleanupLightbox);
  lightbox?.addEventListener('click', (e) => {
    if (e.target === lightbox || e.target === lightboxStage) closeLightbox();
  });
  document.getElementById('lb-close')?.addEventListener('click', closeLightbox);
  document.getElementById('lb-prev')?.addEventListener('click', () => stepLightbox(-1));
  document.getElementById('lb-next')?.addEventListener('click', () => stepLightbox(1));

  document.addEventListener('keydown', (e) => {
    if (!lightbox?.open) return;
    if (e.key === 'ArrowRight') stepLightbox(1);
    if (e.key === 'ArrowLeft') stepLightbox(-1);
  });

  lightbox?.addEventListener('touchstart', (e) => {
    if (e.touches?.length === 1) touchStartX = e.touches[0].clientX;
  }, { passive: true });
  lightbox?.addEventListener('touchend', (e) => {
    if (touchStartX === null || !e.changedTouches?.length) return;
    const dx = e.changedTouches[0].clientX - touchStartX;
    touchStartX = null;
    if (Math.abs(dx) > 48) stepLightbox(dx < 0 ? 1 : -1);
  }, { passive: true });

  try {
    const savedMode = sessionStorage.getItem(FILTERS.theme.storageKey);
    if (['all', 'light', 'dark', 'light-2x'].includes(savedMode)) setFilter('theme', savedMode);
    const savedDevice = sessionStorage.getItem(FILTERS.device.storageKey);
    if (savedDevice && document.querySelector(`.device-tab[data-device="${CSS.escape(savedDevice)}"]`)) {
      setFilter('device', savedDevice);
    }
  } catch {
    // Ignore storage errors in private/restricted contexts.
  }

  openSectionForHash(location.hash);
  syncSectionActionButtons();

  if (location.protocol === 'http:' || location.protocol === 'https:') {
    (async () => {
      try {
        const res = await fetch('build-meta.json', { cache: 'no-store' });
        if (!res.ok) return;
        const meta = await res.json();
        if (!meta) return;
        const el = document.getElementById('build-meta');
        const parts = [
          meta.branch && `branch: ${meta.branch}`,
          meta.shortSha && `commit: ${meta.shortSha}`,
          meta.publishedAt,
        ].filter(Boolean);
        el.replaceChildren();
        for (const text of parts) {
          const item = document.createElement('span');
          item.className = 'build-meta-item';
          item.textContent = text;
          el.appendChild(item);
        }
        if (meta.runUrl) {
          const link = document.createElement('a');
          link.className = 'build-meta-item';
          link.href = meta.runUrl;
          link.target = '_blank';
          link.rel = 'noopener noreferrer';
          link.textContent = 'View CI Run';
          el.appendChild(link);
        }
        el.hidden = false;
      } catch {
        // Build metadata is optional when browsing locally.
      }
    })();
  }
})();
