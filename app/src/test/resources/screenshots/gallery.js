(() => {
  'use strict';

  const FILTERS = {
    theme: {
      bodyAttr: 'data-theme-filter',
      tabSelector: '.theme-tab',
      tabAttr: 'mode',
      storageKey: 'seshatGalleryTheme',
    },
    device: {
      bodyAttr: 'data-device-filter',
      tabSelector: '.device-tab',
      tabAttr: 'device',
      storageKey: 'seshatGalleryDevice',
    },
  };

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
    if (!frame) return false;
    const themeMode = document.body.getAttribute('data-theme-filter') || 'all';
    const deviceMode = document.body.getAttribute('data-device-filter') || 'all';
    return (
      (themeMode === 'all' || frame.dataset.theme === themeMode) &&
      (deviceMode === 'all' || frame.dataset.device === deviceMode)
    );
  }

  function mountFrameImage(frame) {
    if (!frame || frame.querySelector('.shot-img') || !frame.dataset.src) return;
    const img = document.createElement('img');
    img.className = 'shot-img';
    img.src = frame.dataset.src;
    img.alt = frame.dataset.alt || '';
    img.dataset.caption = frame.dataset.caption || '';
    const w = Number(frame.dataset.width);
    const h = Number(frame.dataset.height);
    if (w > 0) img.width = w;
    if (h > 0) img.height = h;
    img.loading = 'lazy';
    img.decoding = 'async';
    frame.appendChild(img);
  }

  function syncSectionImages(section) {
    if (!section) return;
    for (const frame of section.querySelectorAll('.shot-frame')) {
      if (section.open && frameMatchesFilters(frame)) {
        mountFrameImage(frame);
      } else {
        frame.querySelector('.shot-img')?.remove();
      }
    }
  }

  function syncSectionActionButtons() {
    const visibleSections = [...document.querySelectorAll('.journey-section:not(.empty-filter)')];
    const allOpen = visibleSections.length === 0 || visibleSections.every((s) => s.open);
    const allClosed = visibleSections.length === 0 || visibleSections.every((s) => !s.open);
    if (expandAllBtn) expandAllBtn.disabled = allOpen;
    if (collapseAllBtn) collapseAllBtn.disabled = allClosed;
  }

  function setAllSectionsOpen(open) {
    for (const section of document.querySelectorAll('.journey-section:not(.empty-filter)')) {
      section.open = open;
      syncSectionImages(section);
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
        const matchingFrames = [...card.querySelectorAll('.shot-frame')].filter(frameMatchesFilters);
        const hasVisible = matchingFrames.length > 0;
        card.classList.toggle('empty-filter', !hasVisible);
        if (hasVisible) {
          visibleSteps += 1;
          visibleFrames += matchingFrames.length;
        }
      }
      const sectionEmpty = visibleSteps === 0;
      section.classList.toggle('empty-filter', sectionEmpty);
      if (!sectionEmpty) visibleSectionsCount += 1;
      const meta = section.querySelector('.section-meta');
      if (meta) {
        const states = visibleSteps === 1 ? '1 state' : `${visibleSteps} states`;
        const shots = visibleFrames === 1 ? '1 PNG' : `${visibleFrames} PNGs`;
        meta.textContent = `${states} · ${shots}`;
      }
      syncSectionImages(section);
    }
    if (emptyFilterState) {
      emptyFilterState.hidden = sections.length === 0 || visibleSectionsCount > 0;
    }
    syncSectionActionButtons();
  }

  function setFilter(kind, value) {
    const cfg = FILTERS[kind];
    document.body.setAttribute(cfg.bodyAttr, value);
    for (const btn of document.querySelectorAll(cfg.tabSelector)) {
      btn.classList.toggle('active', btn.dataset[cfg.tabAttr] === value);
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
      syncSectionImages(section);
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
    document.body.style.overflow = '';
  }

  function openLightboxFor(imgEl) {
    if (!lightbox) return;
    activeShots = [...document.querySelectorAll('.shot-img')].filter((img) => {
      const section = img.closest('.journey-section');
      return (!section || section.open) && frameMatchesFilters(img.closest('.shot-frame'));
    });
    activeIndex = activeShots.indexOf(imgEl);
    if (activeIndex < 0) return;
    renderLightbox();
    if (typeof lightbox.showModal === 'function') {
      if (!lightbox.open) lightbox.showModal();
    } else {
      lightbox.setAttribute('open', '');
    }
    document.body.style.overflow = 'hidden';
  }

  function stepLightbox(delta) {
    if (!activeShots.length) return;
    activeIndex = (activeIndex + delta + activeShots.length) % activeShots.length;
    renderLightbox();
  }

  function closeLightbox() {
    if (!lightbox) return;
    if (typeof lightbox.close === 'function' && lightbox.open) {
      lightbox.close();
    } else {
      lightbox.removeAttribute('open');
      cleanupLightbox();
    }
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
    if (!event.target?.matches('.journey-section')) return;
    syncSectionImages(event.target);
    syncSectionActionButtons();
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
    if (e.key === 'Escape' && typeof lightbox.close !== 'function') closeLightbox();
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
        el.classList.add('visible');
      } catch {
        // Build metadata is optional when browsing locally.
      }
    })();
  }
})();
