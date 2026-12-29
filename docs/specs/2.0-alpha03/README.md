# Featured 2.0.0-alpha03

[Публикация](https://github.com/androidbroadcast/Featured/actions/runs/52330593380) · [BOM в Maven Central](https://repo.maven.apache.org/maven2/dev/androidbroadcast/featured/featured-bom/2.0.0-alpha03/) · [Исходники релиза](https://github.com/androidbroadcast/Featured/tree/b004ee162dcd6151fcfe2c4adb6fa74079449459)

Начните с [подключения к многомодульному Android-приложению](integration.md). Если в проекте уже есть alpha02, сначала [перенесите настройки и пересоберите модули](integration.md#миграция-с-alpha02). Плагины, библиотеки и сгенерированные метаданные разных версий несовместимы.

## Где менять поведение флага

| Задача | Где менять |
| --- | --- |
| Добавить Boolean-флаг, default и описание | В `flags("CheckoutFlags")` модуля фичи. Ключ уникален в графе приложения. |
| Открыть геттер другим модулям | В общей библиотеке задайте группе `FeaturedVisibility.PUBLIC` и экспортируйте core через `api`. |
| Менять режим между сборками | В одной записи `config` укажите базовый режим и полные замены для профилей. Каталог может лежать отдельно от фичи. |
| Подключить каталог к продукту | Добавьте зависимость на модуль каталога. В `profiles` сопоставьте выходы приложения с профилями. |
| Узнать, почему выбран режим | Откройте `build/featured/<output>/policy.txt` в конечном модуле. Для текущего значения и подмен используйте Inspector. |

Без записи в каталоге обычный Boolean использует локальный default. Добавьте `requireConfig()`, если отсутствие настройки должно останавливать сборку. Для флага с настройками внутри декларации, например `remoteKey` или `forceFor`, сначала перенесите весь режим в каталог. Для Int, Long, Double и String настройки остаются в декларации.

## Руководства

- [Каталог, профили Android, JVM и iOS](../2.0/dsl.md) и [пример для трёх платформ](../../../sample/README.md)
- [Compose](../../../featured-compose/README.md), [Inspector](../../../featured-inspector/README.md) и [сохранение подмен](../../../featured-overrides/README.md)
- [Подключение Firebase](../../../providers/firebase/README.md) и [проверка с тестовым сервером](firebase-live.md)
- [Unit- и UI-тесты](../../../featured-testing/README.md)
- [Проверка удаления точек входа](../2.0/removal.md) и [проверка публикаций](verification.md)
