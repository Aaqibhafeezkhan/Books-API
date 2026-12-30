const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

const source = fs.readFileSync('src/main/resources/static/app.js', 'utf8');

function makeElement(id) {
    const listeners = new Map();
    const classes = new Set();
    const element = {
        id,
        value: id === 'filterType' ? 'all' : id === 'sortType' ? 'relevance' : '',
        textContent: '',
        innerHTML: '',
        className: '',
        disabled: false,
        children: [],
        parentElement: null,
        src: '',
        alt: '',
        title: '',
        classList: {
            add(name) { classes.add(name); },
            remove(name) { classes.delete(name); },
            toggle(name, force) {
                if (force === undefined ? !classes.has(name) : force) classes.add(name);
                else classes.delete(name);
            },
            contains(name) { return classes.has(name); }
        },
        addEventListener(type, callback) {
            if (!listeners.has(type)) listeners.set(type, []);
            listeners.get(type).push(callback);
        },
        async fire(type, event = {}) {
            const callbacks = listeners.get(type) || [];
            for (const callback of callbacks) await callback(event);
        },
        appendChild(child) {
            child.parentElement = this;
            this.children.push(child);
            return child;
        },
        append(...children) { children.forEach(child => this.appendChild(child)); },
        replaceChildren(...children) { this.children = []; children.forEach(child => this.appendChild(child)); },
        remove() {},
        attributes: {},
        focused: false,
        setAttribute(name, value) { this.attributes[name] = String(value); },
        removeAttribute(name) { delete this.attributes[name]; },
        focus() { this.focused = true; },
    };
    Object.defineProperty(element, 'innerHTML', {
        get() { return element._innerHTML || ''; },
        set(value) {
            element._innerHTML = value;
            if (value === '') element.children = [];
        }
    });
    return element;
}

function createApp(fetchImpl) {
    const ids = [
        'searchInput', 'filterType', 'searchBtn', 'curlCommand',
        'jsonResponse', 'results', 'bookGrid', 'resultCount', 'loader',
        'sortType', 'previousPage', 'nextPage', 'pageStatus', 'paginationControls', 'suggestionList', 'suggestionStatus'
    ];
    const elements = Object.fromEntries(ids.map(id => [id, makeElement(id)]));
    elements.paginationControls.appendChild(elements.pageStatus);
    let ready;
    const document = {
        getElementById(id) { return elements[id] || null; },
        addEventListener(type, callback) { if (type === 'DOMContentLoaded') ready = callback; },
        createElement(tag) { return makeElement(tag); },
        createTextNode(text) { return { textContent: text }; }
    };
    const context = {
        document,
        window: { location: { origin: 'https://books.example' } },
        URL,
        URLSearchParams,
        AbortController,
        fetch: fetchImpl,
        setTimeout,
        clearTimeout,
        console
    };
    vm.runInNewContext(source, context);
    ready();
    return { elements };
}

const response = data => ({
    ok: true,
    status: 200,
    async json() { return data; }
});

async function testBookMetadata() {
    const app = createApp(async () => response({
        books: [
            { title: 'Dune', authors: ['Frank Herbert', 'Brian Herbert'], publishYear: '1965' },
            { title: 'Solo', authors: ['Ursula K. Le Guin'], publishYear: 1972 },
            { title: 'Unknown metadata', authors: [], publishYear: null }
        ],
        page: 0,
        size: 10,
        totalElements: 3,
        totalPages: 1
    }));
    app.elements.searchInput.value = 'dune';
    await app.elements.searchBtn.fire('click');
    const cards = app.elements.bookGrid.children;
    assert.equal(cards.length, 3);
    assert.equal(cards[0].children[1].children[1].textContent, 'Frank Herbert, Brian Herbert');
    assert.equal(cards[0].children[1].children[2].textContent, 'First published 1965');
    assert.equal(cards[1].children[1].children[1].textContent, 'Ursula K. Le Guin');
    assert.equal(cards[1].children[1].children[2].textContent, 'First published 1972');
    assert.equal(cards[2].children[1].children[1].textContent, 'Unknown');
    assert.equal(cards[2].children[1].children[2].textContent, 'Publication year unavailable');
}

async function testPagingRetainsQueryAndSort() {
    const calls = [];
    const app = createApp(async url => {
        calls.push(url);
        const page = Number(new URL(url, 'https://books.example').searchParams.get('page'));
        return response({
            books: [{ title: 'Page ' + (page + 1), authors: [], publishYear: null }],
            page,
            size: 10,
            totalElements: 25,
            totalPages: 3
        });
    });
    app.elements.searchInput.value = 'Dune';
    app.elements.filterType.value = 'author';
    app.elements.sortType.value = 'newest';
    await app.elements.searchBtn.fire('click');
    assert.equal(new URL(calls[0], 'https://books.example').pathname, '/api/v1/books/search');
    assert.equal(app.elements.pageStatus.textContent, 'Page 1 of 3');
    assert.equal(app.elements.previousPage.disabled, true);
    assert.equal(app.elements.nextPage.disabled, false);

    await app.elements.nextPage.fire('click');
    await new Promise(resolve => setImmediate(resolve));
    const second = new URL(calls[1], 'https://books.example');
    assert.equal(second.pathname, '/api/v1/books/search');
    assert.equal(second.searchParams.get('page'), '1');
    assert.equal(second.searchParams.get('filterType'), 'author');
    assert.equal(second.searchParams.get('filterValue'), 'Dune');
    assert.equal(second.searchParams.get('sort'), 'newest');
    assert.equal(app.elements.pageStatus.textContent, 'Page 2 of 3');

    await app.elements.previousPage.fire('click');
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(new URL(calls[2], 'https://books.example').searchParams.get('page'), '0');
    assert.equal(app.elements.pageStatus.textContent, 'Page 1 of 3');
}

async function testNewSearchIgnoresLateOlderResponse() {
    let resolveOld;
    let resolveNew;
    const app = createApp(url => new Promise(resolve => {
        if (url.includes('older')) resolveOld = resolve;
        else resolveNew = resolve;
    }));
    app.elements.searchInput.value = 'older';
    const oldRequest = app.elements.searchBtn.fire('click');

    app.elements.searchInput.value = 'newer';
    const newRequest = app.elements.searchInput.fire('keypress', { key: 'Enter' });
    resolveNew(response({
        books: [{ title: 'Newer result', authors: [], publishYear: 2025 }],
        page: 0,
        size: 10,
        totalElements: 1,
        totalPages: 1
    }));
    await newRequest;

    resolveOld(response({
        books: [{ title: 'Older stale result', authors: [], publishYear: 1990 }],
        page: 0,
        size: 10,
        totalElements: 1,
        totalPages: 1
    }));
    await oldRequest;

    assert.equal(app.elements.bookGrid.children.length, 1);
    assert.equal(app.elements.bookGrid.children[0].children[1].children[0].textContent, 'Newer result');
    assert.equal(app.elements.searchBtn.disabled, false);
    assert.equal(app.elements.loader.classList.contains('hidden'), true);
}

async function testMetadataRendersAsInertText() {
    const title = '<script>alert(1)</script>';
    const author = '<img src=x onerror=alert(1)>';
    const subject = '<svg onload=alert(1)>';
    const app = createApp(async () => response({
        books: [{ title, authors: [author], subjects: [subject], publishYear: 2024, coverUrl: 'javascript:alert(1)' }],
        page: 0, size: 10, totalElements: 1, totalPages: 1
    }));
    app.elements.searchInput.value = 'xss';
    await app.elements.searchBtn.fire('click');
    const card = app.elements.bookGrid.children[0];
    assert.equal(card.children[1].children[0].textContent, title);
    assert.equal(card.children[1].children[1].textContent, author);
    assert.equal(card.children[0].children[0].src, 'https://via.placeholder.com/200x300?text=No+Cover');
    const json = app.elements.jsonResponse.innerHTML;
    assert.ok(!json.includes('<script>'));
    assert.ok(!json.includes('<img'));
    assert.ok(!json.includes('<svg'));
    assert.ok(json.includes('&lt;script&gt;'));
    assert.ok(json.includes('&lt;svg'));
}

async function testSearchFailuresDoNotLookLikeEmptyResults() {
    let call = 0;
    const app = createApp(async () => {
        call += 1;
        if (call === 1) {
            return response({
                books: [{ title: 'Previous result', authors: [], publishYear: 2020 }],
                page: 0, size: 10, totalElements: 1, totalPages: 1
            });
        }
        return {
            ok: false,
            status: 503,
            async json() {
                return {
                    errorCode: 'UPSTREAM_UNAVAILABLE',
                    message: 'The book service is temporarily unavailable'
                };
            }
        };
    });
    app.elements.searchInput.value = 'first';
    await app.elements.searchBtn.fire('click');
    assert.equal(app.elements.bookGrid.children.length, 1);
    app.elements.searchInput.value = 'second';
    await app.elements.searchBtn.fire('click');
    assert.equal(app.elements.bookGrid.children.length, 0);
    assert.match(app.elements.resultCount.textContent, /Search failed/);
    assert.match(app.elements.resultCount.textContent, /temporarily unavailable/);
    assert.match(app.elements.jsonResponse.innerHTML, /REQUEST_FAILED/);
    assert.equal(app.elements.loader.classList.contains('hidden'), true);
    assert.equal(app.elements.searchBtn.disabled, false);
}

async function testMalformedJsonAndSuccessfulEmptyResults() {
    const malformed = createApp(async () => ({
        ok: true, status: 200,
        async json() { throw new SyntaxError('invalid'); }
    }));
    malformed.elements.searchInput.value = 'broken';
    await malformed.elements.searchBtn.fire('click');
    assert.match(malformed.elements.resultCount.textContent, /Search failed/);
    assert.match(malformed.elements.resultCount.textContent, /invalid JSON/);
    assert.equal(malformed.elements.loader.classList.contains('hidden'), true);

    const empty = createApp(async () => response({
        books: [], page: 0, size: 10, totalElements: 0, totalPages: 0
    }));
    empty.elements.searchInput.value = 'no matches';
    await empty.elements.searchBtn.fire('click');
    assert.match(empty.elements.resultCount.textContent, /No results found/);
    assert.doesNotMatch(empty.elements.resultCount.textContent, /Search failed/);
}

async function testCoverUrlProtocolValidation() {
    const placeholder = 'https://via.placeholder.com/200x300?text=No+Cover';
    const dangerous = [
        'javascript:alert(1)',
        '  JaVaScRiPt:alert(1)  ',
        'data:text/html,<script>alert(1)</script>',
        'vbscript:msgbox(1)',
        '//evil.example/x.jpg',
        '/covers/x.jpg',
        'not a url',
        '',
        null
    ];
    for (const coverUrl of dangerous) {
        const app = createApp(async () => response({
            books: [{ title: 'T', authors: [], publishYear: 2024, coverUrl }],
            page: 0, size: 10, totalElements: 1, totalPages: 1
        }));
        app.elements.searchInput.value = 'cover';
        await app.elements.searchBtn.fire('click');
        assert.equal(app.elements.bookGrid.children[0].children[0].children[0].src, placeholder, String(coverUrl));
    }
    const app = createApp(async () => response({
        books: [{ title: 'Tom & Jerry <3', authors: [], publishYear: 2024, coverUrl: 'https://covers.example/tom.jpg' }],
        page: 0, size: 10, totalElements: 1, totalPages: 1
    }));
    app.elements.searchInput.value = 'tom';
    await app.elements.searchBtn.fire('click');
    const card = app.elements.bookGrid.children[0];
    assert.equal(card.children[0].children[0].src, 'https://covers.example/tom.jpg');
    assert.equal(card.children[1].children[0].textContent, 'Tom & Jerry <3');
    assert.ok(app.elements.jsonResponse.innerHTML.includes('Tom &amp; Jerry &lt;3'));
}

async function testEmptySuccessfulResultShowsEmptyState() {
    const app = createApp(async () => response({
        books: [], page: 0, size: 10, totalElements: 0, totalPages: 0
    }));
    app.elements.searchInput.value = 'nothing';
    await app.elements.searchBtn.fire('click');
    assert.equal(app.elements.resultCount.textContent, '// No results found in the database');
    assert.equal(app.elements.loader.classList.contains('hidden'), true);
    assert.equal(app.elements.searchBtn.disabled, false);
}

async function testNonSuccessStatusShowsError() {
    for (const status of [404, 500]) {
        const app = createApp(async () => ({
            ok: false,
            status,
            async json() { return { error: 'failure' }; }
        }));
        app.elements.searchInput.value = 'broken';
        await app.elements.searchBtn.fire('click');
        assert.equal(app.elements.resultCount.textContent, '// Search failed. Search failed with HTTP ' + status + '.', String(status));
        assert.ok(app.elements.jsonResponse.innerHTML.includes('Search failed with HTTP ' + status + '.'), String(status));
        assert.equal(app.elements.loader.classList.contains('hidden'), true, String(status));
        assert.equal(app.elements.searchBtn.disabled, false, String(status));
    }
}

async function testUnparseableJsonShowsError() {
    const app = createApp(async () => ({
        ok: true,
        status: 200,
        async json() { throw new SyntaxError('Unexpected token < in JSON'); }
    }));
    app.elements.searchInput.value = 'html';
    await app.elements.searchBtn.fire('click');
    assert.equal(app.elements.resultCount.textContent, '// Search failed. The server returned an invalid JSON response.');
    assert.ok(app.elements.jsonResponse.innerHTML.includes('The server returned an invalid JSON response.'));
    assert.equal(app.elements.loader.classList.contains('hidden'), true);
    assert.equal(app.elements.searchBtn.disabled, false);
}

async function testMalformedSuccessBodyIsNotShownAsEmpty() {
    const app = createApp(async () => response({
        page: 0, size: 10, totalElements: 0, totalPages: 0
    }));
    app.elements.searchInput.value = 'malformed';
    await app.elements.searchBtn.fire('click');
    assert.notEqual(
        app.elements.resultCount.textContent,
        '// No results found in the database',
        'malformed success body (no books array) was shown as an empty result'
    );
    assert.equal(app.elements.resultCount.textContent, '// Search failed. Malformed search response');
    assert.ok(app.elements.jsonResponse.innerHTML.includes('Malformed search response'));
    assert.equal(app.elements.loader.classList.contains('hidden'), true);
    assert.equal(app.elements.searchBtn.disabled, false);
}


async function waitForSuggestions() {
    await new Promise(resolve => setTimeout(resolve, 300));
}

async function testSuggestionsAreDebouncedAccessibleAndKeyboardSelectable() {
    const calls = [];
    const app = createApp(async url => {
        calls.push(url);
        return response({ suggestions: [
            { title: 'Dune', authors: ['Frank Herbert'] },
            { title: 'Dune Messiah', authors: ['Frank Herbert'] }
        ] });
    });
    const input = app.elements.searchInput;
    input.value = 'd';
    await input.fire('input');
    await new Promise(resolve => setTimeout(resolve, 100));
    assert.equal(calls.length, 0, 'one character must not request suggestions');
    input.value = 'du';
    await input.fire('input');
    assert.equal(input.attributes.role, 'combobox');
    await waitForSuggestions();

    assert.equal(calls.length, 1);
    const request = new URL(calls[0], 'https://books.example');
    assert.equal(request.pathname, '/api/v1/books/suggestions');
    assert.equal(request.searchParams.get('query'), 'du');
    assert.equal(request.searchParams.get('limit'), '5');
    assert.equal(app.elements.suggestionList.children.length, 2);
    assert.equal(input.attributes['aria-expanded'], 'true');
    assert.equal(app.elements.suggestionList.children[0].attributes.role, 'option');

    await input.fire('keydown', { key: 'ArrowDown', preventDefault() { this.prevented = true; } });
    assert.equal(input.attributes['aria-activedescendant'], 'book-suggestion-0');
    assert.equal(app.elements.suggestionList.children[0].attributes['aria-selected'], 'true');
    await input.fire('keydown', { key: 'ArrowDown', preventDefault() { this.prevented = true; } });
    assert.equal(input.attributes['aria-activedescendant'], 'book-suggestion-1');
    await input.fire('keydown', { key: 'Enter', preventDefault() { this.prevented = true; } });
    assert.equal(input.value, 'Dune Messiah');
    assert.equal(input.focused, true);
    assert.equal(input.attributes['aria-expanded'], 'false');
    assert.equal(app.elements.suggestionList.children.length, 0);
    assert.equal(calls.length, 1, 'selecting a suggestion must not submit a search');
}

async function testSuggestionPointerSelectionAndEscape() {
    const app = createApp(async () => response({
        suggestions: [{ title: 'The Left Hand of Darkness', authors: ['Ursula K. Le Guin'] }]
    }));
    app.elements.searchInput.value = 'left';
    await app.elements.searchInput.fire('input');
    await waitForSuggestions();
    const option = app.elements.suggestionList.children[0];
    await option.fire('click');
    assert.equal(app.elements.searchInput.value, 'The Left Hand of Darkness');
    assert.equal(app.elements.suggestionList.children.length, 0);

    app.elements.searchInput.value = 'left';
    await app.elements.searchInput.fire('input');
    await waitForSuggestions();
    await app.elements.searchInput.fire('keydown', { key: 'Escape', preventDefault() { this.prevented = true; } });
    assert.equal(app.elements.searchInput.attributes['aria-expanded'], 'false');
    assert.equal(app.elements.suggestionList.children.length, 0);
}

async function testSuggestionRequestsIgnoreStaleResponses() {
    const pending = new Map();
    const app = createApp(url => new Promise(resolve => {
        const query = new URL(url, 'https://books.example').searchParams.get('query');
        pending.set(query, resolve);
    }));
    const input = app.elements.searchInput;
    input.value = 'old';
    await input.fire('input');
    await waitForSuggestions();
    input.value = 'new';
    await input.fire('input');
    await waitForSuggestions();

    pending.get('new')(response({ suggestions: [{ title: 'New result', authors: [] }] }));
    await new Promise(resolve => setImmediate(resolve));
    pending.get('old')(response({ suggestions: [{ title: 'Old stale result', authors: [] }] }));
    await new Promise(resolve => setImmediate(resolve));

    assert.equal(app.elements.suggestionList.children.length, 1);
    assert.equal(app.elements.suggestionList.children[0].children[0].textContent, 'New result');
}

async function testSuggestionEmptyAndFailureStatesDoNotBreakSearch() {
    const app = createApp(async url => {
        const query = new URL(url, 'https://books.example').searchParams.get('query');
        if (query === 'empty') return response({ suggestions: [] });
        if (query === 'fail') throw new Error('offline');
        return response({ suggestions: [] });
    });
    app.elements.searchInput.value = 'empty';
    await app.elements.searchInput.fire('input');
    await waitForSuggestions();
    assert.equal(app.elements.suggestionList.children.length, 0);
    assert.equal(app.elements.suggestionStatus.textContent, 'No book suggestions.');
    app.elements.searchInput.value = 'fail';
    await app.elements.searchInput.fire('input');
    await waitForSuggestions();
    assert.equal(app.elements.suggestionList.children.length, 0);
    assert.match(app.elements.suggestionStatus.textContent, /temporarily unavailable/);
    assert.equal(app.elements.searchBtn.disabled, false);
}

(async () => {
    await testBookMetadata();
    await testSuggestionsAreDebouncedAccessibleAndKeyboardSelectable();
    await testSuggestionPointerSelectionAndEscape();
    await testSuggestionRequestsIgnoreStaleResponses();
    await testSuggestionEmptyAndFailureStatesDoNotBreakSearch();
    await testMetadataRendersAsInertText();
    await testCoverUrlProtocolValidation();
    await testSearchFailuresDoNotLookLikeEmptyResults();
    await testMalformedJsonAndSuccessfulEmptyResults();
    await testPagingRetainsQueryAndSort();
    await testNewSearchIgnoresLateOlderResponse();
    await testEmptySuccessfulResultShowsEmptyState();
    await testNonSuccessStatusShowsError();
    await testUnparseableJsonShowsError();
    await testMalformedSuccessBodyIsNotShownAsEmpty();
    console.log('Books API playground tests passed');
})().catch(error => {
    console.error(error);
    process.exitCode = 1;
});
