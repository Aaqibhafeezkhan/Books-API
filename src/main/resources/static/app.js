document.addEventListener('DOMContentLoaded', () => {
    const searchInput = document.getElementById('searchInput');
    const filterType = document.getElementById('filterType');
    const searchBtn = document.getElementById('searchBtn');
    const curlCommand = document.getElementById('curlCommand');
    const jsonResponse = document.getElementById('jsonResponse');
    const resultsSection = document.getElementById('results');
    const bookGrid = document.getElementById('bookGrid');
    const resultCount = document.getElementById('resultCount');
    const loader = document.getElementById('loader');
    const sortType = document.getElementById('sortType');
    const previousPageBtn = document.getElementById('previousPage');
    const nextPageBtn = document.getElementById('nextPage');
    const pageStatus = document.getElementById('pageStatus');
    const suggestionList = document.getElementById('suggestionList');
    const suggestionStatus = document.getElementById('suggestionStatus');
    if (searchInput) {
        searchInput.setAttribute('role', 'combobox');
        searchInput.setAttribute('aria-autocomplete', 'list');
        searchInput.setAttribute('aria-expanded', 'false');
        searchInput.setAttribute('aria-controls', 'suggestionList');
    }

    let currentPage = 0;
    let totalPages = 0;
    let activeRequestId = 0;
    let activeSearchController = null;
    let suggestionTimer = null;
    let suggestionController = null;
    let suggestionRequestId = 0;
    let suggestions = [];
    let activeSuggestionIndex = -1;

    const updateCurl = () => {
        const query = searchInput.value || '...';
        const type = filterType.value;
        const sort = sortType.value || 'relevance';
        const params = new URLSearchParams();
        if (type === 'all') {
            params.set('query', query);
        } else {
            params.set('filterType', type);
            params.set('filterValue', query);
        }
        params.set('page', String(currentPage));
        params.set('size', '10');
        params.set('sort', sort);
        const url = window.location.origin + '/api/v1/books/search?' + params.toString();

        const keyword = document.createElement('span');
        keyword.className = 'c-keyword';
        keyword.textContent = 'curl';
        const urlSpan = document.createElement('span');
        urlSpan.className = 'c-string';
        urlSpan.textContent = '"' + url + '"';
        curlCommand.replaceChildren(keyword, document.createTextNode(' -X GET \\'), urlSpan);
    };

    const clearSuggestions = (message = '') => {
        suggestions = [];
        activeSuggestionIndex = -1;
        if (suggestionList) {
            suggestionList.replaceChildren();
            suggestionList.classList.add('hidden');
        }
        searchInput.setAttribute('aria-expanded', 'false');
        searchInput.removeAttribute('aria-activedescendant');
        if (suggestionStatus) suggestionStatus.textContent = message;
    };

    const cancelSuggestions = (message = '') => {
        if (suggestionTimer !== null) {
            clearTimeout(suggestionTimer);
            suggestionTimer = null;
        }
        suggestionRequestId += 1;
        if (suggestionController) {
            suggestionController.abort();
            suggestionController = null;
        }
        clearSuggestions(message);
    };

    const selectSuggestion = suggestion => {
        if (!suggestion || typeof suggestion.title !== 'string') return;
        searchInput.value = suggestion.title;
        cancelSuggestions();
        updateCurl();
        searchInput.focus();
    };

    const setActiveSuggestion = index => {
        if (!suggestions.length) return;
        activeSuggestionIndex = (index + suggestions.length) % suggestions.length;
        Array.from(suggestionList.children).forEach((option, optionIndex) => {
            const active = optionIndex === activeSuggestionIndex;
            option.setAttribute('aria-selected', String(active));
            option.classList.toggle('is-active', active);
        });
        searchInput.setAttribute('aria-activedescendant', 'book-suggestion-' + activeSuggestionIndex);
    };

    const renderSuggestions = items => {
        suggestions = items
            .filter(item => item && typeof item.title === 'string' && item.title.trim())
            .slice(0, 5)
            .map(item => ({
                title: item.title.trim(),
                authors: Array.isArray(item.authors)
                    ? item.authors.filter(author => typeof author === 'string' && author.trim()).slice(0, 5)
                    : []
            }));
        activeSuggestionIndex = -1;
        if (!suggestions.length) {
            clearSuggestions('No book suggestions.');
            return;
        }
        suggestionList.replaceChildren();
        suggestions.forEach((suggestion, index) => {
            const option = document.createElement('li');
            option.id = 'book-suggestion-' + index;
            option.className = 'suggestion-option';
            option.setAttribute('role', 'option');
            option.setAttribute('aria-selected', 'false');
            const title = document.createElement('span');
            title.className = 'suggestion-title';
            title.textContent = suggestion.title;
            option.appendChild(title);
            if (suggestion.authors.length) {
                const authors = document.createElement('span');
                authors.className = 'suggestion-authors';
                authors.textContent = suggestion.authors.join(', ');
                option.appendChild(authors);
            }
            option.addEventListener('mousedown', event => event.preventDefault());
            option.addEventListener('click', () => selectSuggestion(suggestion));
            suggestionList.appendChild(option);
        });
        suggestionList.classList.remove('hidden');
        searchInput.setAttribute('aria-expanded', 'true');
        if (suggestionStatus) suggestionStatus.textContent = suggestions.length + ' book suggestions available.';
    };

    const scheduleSuggestions = () => {
        cancelSuggestions();
        const query = searchInput.value.trim();
        if (query.length < 2 || !suggestionList) return;
        const requestId = suggestionRequestId;
        suggestionTimer = setTimeout(async () => {
            suggestionTimer = null;
            const controller = new AbortController();
            suggestionController = controller;
            const params = new URLSearchParams({ query, limit: '5' });
            try {
                const response = await fetch('/api/v1/books/suggestions?' + params.toString(), {
                    signal: controller.signal
                });
                let data;
                try {
                    data = await response.json();
                } catch {
                    throw new Error('Invalid suggestions response');
                }
                if (requestId !== suggestionRequestId) return;
                if (!response.ok || !data || !Array.isArray(data.suggestions)) {
                    throw new Error('Suggestions unavailable');
                }
                renderSuggestions(data.suggestions);
            } catch (error) {
                if (requestId !== suggestionRequestId || error.name === 'AbortError') return;
                clearSuggestions('Book suggestions are temporarily unavailable.');
            } finally {
                if (requestId === suggestionRequestId) suggestionController = null;
            }
        }, 250);
    };

    searchInput.addEventListener('input', () => {
        updateCurl();
        scheduleSuggestions();
    });

    searchInput.addEventListener('keydown', event => {
        if (event.key === 'ArrowDown' && suggestions.length) {
            event.preventDefault();
            setActiveSuggestion(activeSuggestionIndex + 1);
        } else if (event.key === 'ArrowUp' && suggestions.length) {
            event.preventDefault();
            setActiveSuggestion(activeSuggestionIndex < 0 ? suggestions.length - 1 : activeSuggestionIndex - 1);
        } else if (event.key === 'Enter' && activeSuggestionIndex >= 0) {
            event.preventDefault();
            selectSuggestion(suggestions[activeSuggestionIndex]);
        } else if (event.key === 'Escape' && (suggestions.length || suggestionTimer !== null || suggestionController)) {
            event.preventDefault();
            cancelSuggestions();
        }
    });

    const updatePagination = (data, requestedPage) => {
        currentPage = Number.isInteger(data.page) && data.page >= 0 ? data.page : requestedPage;
        totalPages = Number.isInteger(data.totalPages) && data.totalPages > 0 ? data.totalPages : 0;
        if (pageStatus) {
            pageStatus.textContent = totalPages > 0
                ? 'Page ' + (currentPage + 1) + ' of ' + totalPages
                : 'No pages available';
        }
        if (previousPageBtn) previousPageBtn.disabled = currentPage <= 0 || totalPages === 0;
        if (nextPageBtn) nextPageBtn.disabled = totalPages === 0 || currentPage >= totalPages - 1;
        if (pageStatus && pageStatus.parentElement) {
            pageStatus.parentElement.classList.toggle('hidden', totalPages <= 1);
        }
    };

    const searchBooks = async (requestedPage = 0) => {
        const query = searchInput.value.trim();
        cancelSuggestions();
        if (!query) return;

        if (activeSearchController) activeSearchController.abort();
        const controller = new AbortController();
        activeSearchController = controller;
        const requestId = ++activeRequestId;

        currentPage = requestedPage;
        resultsSection.classList.remove('hidden');
        bookGrid.replaceChildren();
        resultCount.textContent = '// Searching...';
        if (pageStatus) pageStatus.textContent = 'Loading...';
        if (previousPageBtn) previousPageBtn.disabled = true;
        if (nextPageBtn) nextPageBtn.disabled = true;
        loader.classList.remove('hidden');
        searchBtn.disabled = true;
        searchBtn.textContent = 'Executing...';

        try {
            const type = filterType.value;
            const sort = sortType.value || 'relevance';
            const params = new URLSearchParams({
                page: String(requestedPage),
                size: '10',
                sort
            });
            if (type === 'all') {
                params.set('query', query);
            } else {
                params.set('filterType', type);
                params.set('filterValue', query);
            }

            const response = await fetch('/api/v1/books/search?' + params.toString(), {
                signal: controller.signal
            });
            let data;
            try {
                data = await response.json();
            } catch {
                throw new Error('The server returned an invalid JSON response.');
            }
            if (requestId !== activeRequestId) return;
            if (!response.ok) {
                throw new Error(data && typeof data.message === 'string'
                    ? data.message
                    : 'Search failed with HTTP ' + response.status + '.');
            }
            if (!data || !Array.isArray(data.books)) {
                throw new Error('Malformed search response');
            }

            jsonResponse.innerHTML = syntaxHighlight(data);
            updatePagination(data, requestedPage);
            displayResults(data);
            updateCurl();
        } catch (error) {
            if (requestId !== activeRequestId || error.name === 'AbortError') return;
            const message = error && typeof error.message === 'string' && error.message
                ? error.message
                : 'Please try again.';
            jsonResponse.innerHTML = syntaxHighlight({ error: 'REQUEST_FAILED', message });
            resultsSection.classList.remove('hidden');
            bookGrid.replaceChildren();
            resultCount.textContent = '// Search failed. ' + message;
            if (pageStatus && pageStatus.parentElement) pageStatus.parentElement.classList.add('hidden');
        } finally {
            if (requestId === activeRequestId) {
                activeSearchController = null;
                loader.classList.add('hidden');
                searchBtn.disabled = false;
                searchBtn.textContent = 'Execute Request';
            }
        }
    };

    const syntaxHighlight = (json) => {
        if (typeof json !== 'string') {
            json = JSON.stringify(json, null, 2);
        }
        // Book metadata is upstream-controlled: escape it before this
        // string is assigned via innerHTML, so tags render as inert text.
        json = json.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
        return json.replace(/("(\\u[a-zA-Z0-9]{4}|\\[^u]|[^\\"])*"(\s*:)?|\b(true|false|null)\b|-?\d+(?:\.\d*)?(?:[eE][+\-]?\d+)?)/g, (match) => {
            let cls = 'c-number';
            if (/^"/.test(match)) {
                if (/:$/.test(match)) {
                    cls = 'c-key';
                } else {
                    cls = 'c-string';
                }
            } else if (/true|false/.test(match)) {
                cls = 'c-keyword';
            } else if (/null/.test(match)) {
                cls = 'c-keyword';
            }
            return `<span class="${cls}">${match}</span>`;
        });
    };

    const safeHttpUrl = (value) => {
        if (typeof value !== 'string' || !value.trim()) return null;
        try {
            const url = new URL(value.trim());
            return url.protocol === 'http:' || url.protocol === 'https:' ? url.href : null;
        } catch {
            return null;
        }
    };

    const displayResults = (data) => {
        bookGrid.replaceChildren();
        resultsSection.classList.remove('hidden');

        if (!data.books || data.books.length === 0) {
            resultCount.textContent = '// No results found in the database';
            return;
        }

        resultCount.textContent = '// Found ' + data.totalElements + ' records';

        data.books.forEach(book => {
            const card = document.createElement('div');
            card.className = 'mini-card';

            const authors = Array.isArray(book.authors)
                ? book.authors.filter(author => typeof author === 'string' && author.trim()).join(', ')
                : '';
            const authorText = authors || 'Unknown';
            const rawYear = book.publishYear;
            const publishYear = typeof rawYear === 'number' && Number.isInteger(rawYear) && rawYear > 0 && rawYear <= 9999
                ? String(rawYear)
                : typeof rawYear === 'string' && /^\d{1,4}$/.test(rawYear.trim())
                    ? rawYear.trim()
                    : '';

            const cover = safeHttpUrl(book.coverUrl) || 'https://via.placeholder.com/200x300?text=No+Cover';

            const thumb = document.createElement('div');
            thumb.className = 'mini-thumb';
            const image = document.createElement('img');
            image.src = cover;
            image.alt = typeof book.title === 'string' ? book.title : 'Book cover';
            image.onerror = () => { image.src = 'https://via.placeholder.com/200x300?text=No+Cover'; };
            thumb.appendChild(image);

            const content = document.createElement('div');
            content.className = 'mini-content';
            const title = document.createElement('h4');
            title.textContent = typeof book.title === 'string' && book.title.trim() ? book.title : 'Untitled';
            title.title = title.textContent;

            const author = document.createElement('p');
            author.className = 'book-authors';
            author.textContent = authorText;

            const publishDates = Array.isArray(book.publishDates)
                ? book.publishDates.filter(date => typeof date === 'string' && date.trim()).slice(0, 3).join(', ')
                : '';
            const year = document.createElement('p');
            year.className = 'book-year';
            year.textContent = (publishYear ? 'First published ' + publishYear : 'Publication year unavailable')
                + (publishDates ? ' · Editions: ' + publishDates : '');

            content.append(title, author, year);
            card.append(thumb, content);
            bookGrid.appendChild(card);
        });
    };

    filterType.addEventListener('change', () => {
        currentPage = 0;
        updateCurl();
    });
    sortType.addEventListener('change', () => {
        currentPage = 0;
        updateCurl();
    });
    searchBtn.addEventListener('click', () => searchBooks(0));
    searchInput.addEventListener('keypress', (e) => e.key === 'Enter' && searchBooks(0));
    previousPageBtn.addEventListener('click', () => {
        if (currentPage > 0) searchBooks(currentPage - 1);
    });
    nextPageBtn.addEventListener('click', () => {
        if (currentPage < totalPages - 1) searchBooks(currentPage + 1);
    });

    updateCurl();
});
