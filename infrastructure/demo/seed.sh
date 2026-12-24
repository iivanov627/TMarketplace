#!/usr/bin/env bash
# Run on the Compose host for a demo, or use an existing ADMIN over HTTPS.
set -euo pipefail
set +x
umask 077
cd -- "$(dirname -- "$0")"

die() { printf 'Ошибка: %s\n' "$*" >&2; exit 1; }
usage() {
    cat <<'HELP'
bash infrastructure/demo/seed.sh --bootstrap
    Локальный Compose. Войти как ADMIN или создать новый демо-ADMIN в auth-db.
    Логин и пароль вводятся в запросе или задаются в SEED_ADMIN_LOGIN/SEED_ADMIN_PASSWORD.
bash infrastructure/demo/seed.sh
    Только API. Ввести access token администратора или задать SEED_ADMIN_TOKEN
    либо SEED_ADMIN_LOGIN и SEED_ADMIN_PASSWORD.
    SEED_BASE_URL по умолчанию http://127.0.0.1:8080, SEED_SELLER_ID по умолчанию ID админа.
HELP
}

case "$*" in
    --help|-h) usage; exit 0 ;;
    --bootstrap) bootstrap=1 ;;
    '') bootstrap=0 ;;
    *) usage >&2; exit 2 ;;
esac
for tool in jq curl; do
    command -v "$tool" >/dev/null || die "Нужен $tool. См. инструкцию в README.md."
done

base=${SEED_BASE_URL:-http://127.0.0.1:8080}
base=${base%/}
if (( bootstrap )); then
    [[ $base == http://127.0.0.1:8080 ]] || die '--bootstrap работает только с локальным Gateway на 127.0.0.1:8080.'
    for tool in docker; do
        command -v "$tool" >/dev/null || die "Для --bootstrap нужен $tool."
    done
elif [[ ! $base =~ ^https://[a-zA-Z0-9.-]+(:[0-9]+)?$ && ! $base =~ ^http://(localhost|127\.0\.0\.1)(:[0-9]+)?$ ]]; then
    die 'Укажи SEED_BASE_URL без пути, например https://demo.example.com. HTTP разрешён только локально.'
fi

# Native Windows jq can write CRLF even when used from Git Bash.
json() { jq -M "$@" | tr -d '\r'; }
uuid() { [[ $1 =~ ^[0-9a-fA-F]{8}-([0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}$ ]]; }

# Keep passwords and Bearer headers out of the command line and error messages.
# Call directly: response body and HTTP status are returned in reply and code.
request() {
    local method=$1 path=$2 token=${3:-} body=${4:-} allowed=${5:-} input='' raw detail
    local -a args=(-q -sS --connect-timeout 5 --max-time 40 --globoff
        -X "$method" -H 'Accept: application/json' -w $'\n%{http_code}')
    if [[ -n $token ]]; then
        [[ $token =~ ^[A-Za-z0-9_.-]+$ ]] || die 'Ожидался access token без префикса Bearer.'
        args+=(-H @-)
        input="Authorization: Bearer $token"
    fi
    if [[ -n $body ]]; then
        args+=(-H 'Content-Type: application/json')
        if [[ -z $token ]]; then
            args+=(--data-binary @-)
            input=$body
        else
            args+=(--data-binary "$body")
        fi
    fi
    raw=$(curl "${args[@]}" "$base$path" <<< "$input") || die "$method $path — проверь доступность $base."
    raw=${raw//$'\r'/}
    code=${raw##*$'\n'}
    reply=${raw%$'\n'*}
    if [[ $code != 2?? && $code != "$allowed" ]]; then
        detail=''
        if [[ $path == /api/* ]]; then
            detail=$(json -r '.detail // .message // .error // empty' <<< "$reply" 2>/dev/null || true)
        fi
        die "$method $path — HTTP $code $detail"
    fi
}

state="$HOME/.tmarketplace-demo/${base//[^[:alnum:].-]/_}"
mkdir -p "$state"
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
json -e 'type == "array" and length > 0 and
    ([.[].products[].name] | length == (unique | length)) and
    (all(.[].products[] | select((.target // "PUBLISHED") == "PUBLISHED");
        (.image | type) == "string" and (.image | test("^[a-z0-9-]+[.]jpg$"))))' catalog.json >/dev/null ||
    die 'Проверь catalog.json и уникальность названий товаров.'
json -r '.[].products[] | .image // empty' catalog.json > "$tmp/image-list"
while IFS= read -r image; do
    [[ $image =~ ^[a-z0-9-]+\.jpg$ && -s "images/$image" ]] || die "Нет файла images/$image."
done < "$tmp/image-list"
printf 'Gateway %s\n' "$base"
request GET /api/categories
categories=$reply
json -e 'type == "array"' <<< "$categories" >/dev/null || die 'Gateway не вернул список категорий.'

# The trusted Compose operator may provision a NEW demo administrator directly
# in auth-db. This does not bypass email verification for normal API registration
# or alter passwords/roles of existing users. Only a BCrypt hash reaches psql.
provision_admin() {
    local login=$1 password=$2 line hash inserted
    command -v htpasswd >/dev/null || die 'Для нового демо-ADMIN установи apache2-utils (htpasswd).'
    [[ ${#password} -ge 8 && ${#password} -le 72 && $password =~ ^[[:graph:]]+$ &&
        $password =~ [A-Z] && $password =~ [a-z] && $password =~ [0-9] && $password =~ [^[:alnum:]] ]] ||
        die 'Для нового ADMIN нужен пароль 8–72 символа: латиница, цифры и спецсимвол.'
    line=$(printf '%s\n' "$password" | htpasswd -nBi -C 10 seed | tr -d '\r') || die 'Не удалось создать BCrypt-хеш.'
    hash=${line#seed:}
    [[ $hash =~ ^\$2[aby]\$10\$[./A-Za-z0-9]{53}$ ]] || die 'Некорректный BCrypt-хеш.'
    inserted=$(docker compose -f ../docker-compose.yml exec -T auth-db \
        sh -c 'exec psql -X -qAt -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" "$@"' \
        sh -v "login=$login" -v "hash=$hash" <<'SQL'
WITH inserted AS (
    INSERT INTO users (login, password_hash)
    SELECT :'login', :'hash'
    WHERE EXISTS (SELECT 1 FROM roles WHERE name = 'ADMIN')
    ON CONFLICT (login) DO NOTHING
    RETURNING id
), assigned AS (
    INSERT INTO user_roles (user_id, role_id)
    SELECT u.id, r.id FROM inserted u CROSS JOIN roles r WHERE r.name IN ('ADMIN', 'BUYER')
    RETURNING user_id
)
SELECT id FROM inserted WHERE EXISTS (SELECT 1 FROM assigned WHERE user_id = inserted.id);
SQL
    ) || die 'Не удалось создать демо-ADMIN. Проверь миграции и auth-db.'
    uuid "$inserted" || die 'Демо-ADMIN не создан: логин занят или отсутствует роль ADMIN. Существующие аккаунты не менялись.'
    printf 'Создан новый демо-ADMIN.\n'
}

admin=${SEED_ADMIN_TOKEN:-}
if (( bootstrap )) || [[ -n ${SEED_ADMIN_LOGIN:-} ]]; then
    login=${SEED_ADMIN_LOGIN:-}
    password=${SEED_ADMIN_PASSWORD:-}
    if [[ -z $login ]]; then read -r -p 'Логин демо-ADMIN: ' login; fi
    if [[ -z $password ]]; then read -rs -p 'Пароль демо-ADMIN: ' password; printf '\n'; fi
    login=$(printf '%s' "$login" | tr '[:upper:]' '[:lower:]')
    [[ ${#login} -le 100 && $login =~ ^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$ ]] || die 'Нужен корректный email.'
    [[ -n $password && $password != *$'\n'* && $password != *$'\r'* ]] || die 'Нужен пароль без перевода строки.'
    credentials=$(printf '%s\n%s\n' "$login" "$password" | json -Rsc 'split("\n") | {login:.[0],password:.[1]}')
    request POST /auth/login '' "$credentials" 401
    if [[ $code == 401 ]]; then
        (( bootstrap )) || die 'Неверный логин или пароль ADMIN.'
        provision_admin "$login" "$password"
        request POST /auth/login '' "$credentials"
    fi
    admin=$(json -er '.accessToken' <<< "$reply")
    unset password credentials SEED_ADMIN_PASSWORD
elif [[ -z $admin ]]; then
    read -rs -p 'Access token ADMIN без Bearer: ' admin
    printf '\n'
fi
request GET /auth/whoami "$admin"
json -e '.roles | index("ADMIN") != null' <<< "$reply" >/dev/null || die 'Нужна роль ADMIN. Существующим аккаунтам роли не выдаются.'
seller=${SEED_SELLER_ID:-$(json -er '.id' <<< "$reply")}
actor=$admin
uuid "$seller" || die 'Нужен UUID продавца.'

# Reuse the built-in "Электроника" root and any other matching categories.
new_categories=0
ensure_category() {
    local name=$1 parent=$2 attributes=$3 existing body
    existing=$(json -c --arg name "$name" 'first(.[] | select(.name == $name)) // null' <<< "$categories")
    if [[ $existing != null ]]; then
        json -e --argjson parent "$parent" '.parentId == $parent' <<< "$existing" >/dev/null ||
            die "Категория «$name» уже существует в другом разделе."
        category_id=$(json -er '.id' <<< "$existing")
    else
        body=$(json -cn --arg name "$name" --argjson parent "$parent" --argjson attrs "$attributes" \
            '{name:$name, parentId:$parent, attributes:$attrs}')
        request POST /api/categories "$admin" "$body"
        category_id=$(json -er '.id' <<< "$reply")
        categories=$(json -c --argjson item "$reply" '. + [$item]' <<< "$categories")
        new_categories=$((new_categories+1))
    fi
    uuid "$category_id" || die "Некорректный ID категории «$name»."
}

json -c '.[]' catalog.json > "$tmp/groups"
while IFS= read -r group; do
    parent=$(json -r '.parent' <<< "$group")
    leaf=$(json -r '.category // empty' <<< "$group")
    ensure_category "$parent" null '[]'
    if [[ -n $leaf ]]; then
        attrs=$(json -c '[
        {name:"Бренд",type:"STRING",required:true},
        {name:"Цвет",type:"STRING",required:true},
        {name:.metric,type:"INTEGER",unit:.unit,required:true}
        ]' <<< "$group")
        ensure_category "$leaf" "\"$category_id\"" "$attrs"
    fi
    json -c --arg seller "$seller" --arg cat "$category_id" '
        .metric as $metric | .products[] |
        {target:(.target // "PUBLISHED"), image:(.image // ""), draft:{
            sellerId:$seller, categoryId:$cat, name, description, price, stock,
            attributes:(if $metric == null then {} else {"Бренд":.brand,"Цвет":.color,($metric):.value} end)
        }}' <<< "$group" >> "$tmp/items"
done < "$tmp/groups"

# The public endpoint is paged and only lists published products. Remember
# draft IDs immediately, before any subsequent moderation request can fail.
journal="$state/$seller.json"
if [[ ! -e $journal ]]; then printf '{}\n' > "$journal"; fi
remember() {
    json -c --arg name "$name" --arg id "$id" --argjson done "$1" \
        '.[$name] = {id:$id,done:$done}' < "$journal" > "$journal.tmp"
    mv "$journal.tmp" "$journal"
}

page=0
while true; do
    request GET "/api/products?size=100&page=$page"
    json -e '.content | type == "array"' <<< "$reply" >/dev/null || die 'Не удалось прочитать список товаров.'
    json -c --arg seller "$seller" '.content[] | select(.sellerId == $seller)' <<< "$reply" >> "$tmp/public"
    pages=$(json -er '(.totalPages // .page.totalPages) | numbers' <<< "$reply")
    page=$((page+1))
    (( page < pages )) || break
done

created=0
skipped=0
resumed=0
images_uploaded=0
images_present=0
ensure_image() {
    local product_id=$1 image=$2 http
    [[ -n $image ]] || return 0
    request GET "/api/products/$product_id" "$admin"
    if json -e '(.imageUrls // []) | length > 0' <<< "$reply" >/dev/null; then
        images_present=$((images_present+1))
        return 0
    fi
    http=$(curl -q -sS --connect-timeout 5 --max-time 40 --globoff \
        -H @- -F "file=@images/$image;type=image/jpeg" -o "$tmp/upload-reply" \
        -w '%{http_code}' "$base/api/products/$product_id/images" <<< "Authorization: Bearer $admin") ||
        die "Не удалось загрузить $image. Повтори запуск."
    [[ $http == 201 ]] || die "Загрузка $image — HTTP $http. Проверь S3 и повтори запуск."
    request GET "/api/products/$product_id" "$admin"
    json -e '(.imageUrls // []) | length > 0' <<< "$reply" >/dev/null || die "После загрузки $image не найден в карточке."
    images_uploaded=$((images_uploaded+1))
    printf '  Фото: %s\n' "$image"
}
while IFS= read -r item; do
    name=$(json -er '.draft.name' <<< "$item")
    draft=$(json -ec '.draft' <<< "$item")
    target=$(json -er '.target' <<< "$item")
    image=$(json -r '.image' <<< "$item")
    case "$target" in
        PUBLISHED|PENDING_MODERATION|DRAFT) ;;
        *) die "Неизвестный целевой статус $target у «$name»." ;;
    esac
    entry=$(json -c --arg name "$name" '.[$name] // null' < "$journal")
    id=$(json -r '.id // empty' <<< "$entry")
    if [[ -n $id ]]; then
        uuid "$id" || die "Повреждён ID в $journal."
        request GET "/api/products/$id" "$admin" '' 404
        if [[ $code == 404 ]]; then
            id=''
        elif ! json -e --argjson d "$draft" \
            '.sellerId == $d.sellerId and .categoryId == $d.categoryId and .name == $d.name' <<< "$reply" >/dev/null; then
            die "Карточка $id отличается от «$name». Проверь $journal."
        elif json -e '.done' <<< "$entry" >/dev/null; then
            ensure_image "$id" "$image"
            skipped=$((skipped+1))
            continue
        else
            resumed=$((resumed+1))
        fi
    fi
    if [[ -z $id ]]; then
        found=$(json -sr --argjson d "$draft" \
            'first(.[] | select(.categoryId == $d.categoryId and .name == $d.name) | .id) // empty' < "$tmp/public")
        if [[ -n $found ]]; then
            id=$found
            ensure_image "$id" "$image"
            remember true
            skipped=$((skipped+1))
            continue
        fi
        printf 'Создаю «%s»\n' "$name"
        request POST /api/products/drafts "$actor" "$draft"
        id=$(json -er '.id' <<< "$reply")
        uuid "$id" || die "Не получен ID черновика «$name»."
        remember false
        created=$((created+1))
    fi
    status=$(json -er '.status' <<< "$reply")
    while [[ $status != "$target" ]]; do
        case "$status/$target" in
            DRAFT/PUBLISHED|DRAFT/PENDING_MODERATION)
                action=submit-for-moderation; token=$actor; expected=PENDING_MODERATION ;;
            PENDING_MODERATION/PUBLISHED)
                action=approve; token=$admin; expected=APPROVED ;;
            APPROVED/PUBLISHED)
                action=publish; token=$actor; expected=PUBLISHED ;;
            *) die "У «$name» статус $status. Переход к $target не выполнялся." ;;
        esac
        request POST "/api/products/$id/$action" "$token"
        status=$(json -er '.status' <<< "$reply")
        [[ $status == "$expected" ]] || die "После $action получили $status вместо $expected."
    done
    ensure_image "$id" "$image"
    remember true
    printf '  %s  %s  %s\n' "$status" "$name" "$id"
done < "$tmp/items"

printf 'Новых категорий: %d. Товаров создано: %d, продолжено: %d, пропущено: %d.\n' \
    "$new_categories" "$created" "$resumed" "$skipped"
printf 'Фото загружено: %d, уже были: %d.\n' "$images_uploaded" "$images_present"
printf 'Журнал: %s\nПоисковый индекс обновляется асинхронно.\n' "$journal"
