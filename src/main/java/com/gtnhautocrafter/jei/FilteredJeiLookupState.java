package com.gtnhautocrafter.jei;

import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.category.IRecipeCategory;

import javax.annotation.Nullable;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Dynamic {@link Proxy} implementation of JEI's internal {@code ILookupState} interface so our
 * filtered recipe view works seamlessly across both JEI 15.20.x and JEI 15.75+ (including both
 * paginated and scrollbar navigation modes) without linking against internal JEI classes at compile time.
 */
public final class FilteredJeiLookupState implements InvocationHandler {

    private final Constructor<?> ctorStaticFocusedRecipes;
    private final IFocusGroup focuses;
    private final List<IRecipeCategory<?>> categories;
    private final List<Object> focusedRecipesByIndex;

    private int categoryIndex = 0;
    private int recipeIndex = 0;
    private int recipesPerPage = 1;
    @Nullable
    private Object scrollState;

    private FilteredJeiLookupState(
            Constructor<?> ctorStaticFocusedRecipes,
            IFocusGroup focuses,
            List<IRecipeCategory<?>> categories,
            List<Object> focusedRecipesByIndex,
            int initialCategoryIndex) {
        this.ctorStaticFocusedRecipes = ctorStaticFocusedRecipes;
        this.focuses = focuses;
        this.categories = categories;
        this.focusedRecipesByIndex = focusedRecipesByIndex;
        this.categoryIndex = Math.max(0, Math.min(initialCategoryIndex, categories.size() - 1));
        this.scrollState = tryCreateScrollState();
    }

    public static Object createProxy(
            Class<?> lookupStateInterface,
            Constructor<?> ctorStaticFocusedRecipes,
            IFocusGroup focuses,
            Map<IRecipeCategory<?>, List<Object>> filteredMap,
            @Nullable IRecipeCategory<?> preferredCategory) throws ReflectiveOperationException {

        List<IRecipeCategory<?>> cats = new ArrayList<>(filteredMap.keySet());
        List<Object> focusedList = new ArrayList<>(cats.size());
        int preferredIdx = 0;

        for (int i = 0; i < cats.size(); i++) {
            IRecipeCategory<?> cat = cats.get(i);
            List<Object> recipes = filteredMap.get(cat);
            focusedList.add(ctorStaticFocusedRecipes.newInstance(cat, recipes));
            if (cat == preferredCategory) {
                preferredIdx = i;
            }
        }

        FilteredJeiLookupState handler = new FilteredJeiLookupState(
                ctorStaticFocusedRecipes,
                focuses,
                cats,
                focusedList,
                preferredIdx
        );

        return Proxy.newProxyInstance(
                lookupStateInterface.getClassLoader(),
                new Class<?>[]{lookupStateInterface},
                handler
        );
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        String name = method.getName();

        switch (name) {
            case "getFocuses" -> {
                return focuses;
            }
            case "getRecipeCategories" -> {
                return categories;
            }
            case "getFocusedRecipes" -> {
                return focusedRecipesByIndex.get(categoryIndex);
            }
            case "moveToRecipeCategory" -> {
                IRecipeCategory<?> target = (IRecipeCategory<?>) args[0];
                int idx = categories.indexOf(target);
                if (idx >= 0) {
                    categoryIndex = idx;
                    goToFirstPage();
                    return true;
                }
                return false;
            }
            case "nextRecipeCategory" -> {
                categoryIndex = (categoryIndex + 1) % categories.size();
                goToFirstPage();
                return null;
            }
            case "previousRecipeCategory" -> {
                categoryIndex = (categoryIndex - 1 + categories.size()) % categories.size();
                goToFirstPage();
                return null;
            }
            case "goToFirstPage" -> {
                goToFirstPage();
                return null;
            }
            case "getRecipesPerPage" -> {
                return recipesPerPage;
            }
            case "setRecipesPerPage" -> {
                recipesPerPage = Math.max(1, (int) args[0]);
                return null;
            }
            case "getRecipeIndex" -> {
                return recipeIndex;
            }
            case "setRecipeIndex" -> {
                recipeIndex = Math.max(0, (int) args[0]);
                return null;
            }
            case "recipeCount" -> {
                return currentRecipeCount();
            }
            case "pageCount" -> {
                int count = currentRecipeCount();
                if (count <= 0) {
                    return 1;
                }
                return (count + recipesPerPage - 1) / recipesPerPage;
            }
            case "nextPage" -> {
                int count = currentRecipeCount();
                if (count <= recipesPerPage) {
                    return false;
                }
                recipeIndex += recipesPerPage;
                if (recipeIndex >= count) {
                    recipeIndex = 0;
                }
                return true;
            }
            case "previousPage" -> {
                int count = currentRecipeCount();
                if (count <= recipesPerPage) {
                    return false;
                }
                recipeIndex -= recipesPerPage;
                if (recipeIndex < 0) {
                    int pages = (count + recipesPerPage - 1) / recipesPerPage;
                    recipeIndex = (pages - 1) * recipesPerPage;
                }
                return true;
            }
            case "getScrollState" -> {
                return scrollState;
            }
            case "equals" -> {
                return proxy == args[0];
            }
            case "hashCode" -> {
                return System.identityHashCode(proxy);
            }
            case "toString" -> {
                return "FilteredJeiLookupState[" + categories.size() + " categories]";
            }
            default -> {
                if (method.isDefault()) {
                    return MethodHandles.privateLookupIn(method.getDeclaringClass(), MethodHandles.lookup())
                            .findSpecial(
                                    method.getDeclaringClass(),
                                    method.getName(),
                                    MethodType.methodType(method.getReturnType(), method.getParameterTypes()),
                                    method.getDeclaringClass()
                            )
                            .bindTo(proxy)
                            .invokeWithArguments(args == null ? new Object[0] : args);
                }
                return defaultReturn(method.getReturnType());
            }
        }
    }

    private void goToFirstPage() {
        this.recipeIndex = 0;
        if (scrollState != null) {
            try {
                Method setOffset = scrollState.getClass().getMethod("setScrollOffsetY", float.class);
                setOffset.invoke(scrollState, 0.0f);
            } catch (Exception ignored) {
            }
        }
    }

    private int currentRecipeCount() {
        try {
            Object focused = focusedRecipesByIndex.get(categoryIndex);
            List<?> list = (List<?>) focused.getClass().getMethod("getRecipes").invoke(focused);
            return list.size();
        } catch (Exception e) {
            return 0;
        }
    }

    @Nullable
    private static Object tryCreateScrollState() {
        try {
            Class<?> cls = Class.forName("mezz.jei.gui.recipes.RecipeGuiScrollState");
            Constructor<?> ctor = cls.getDeclaredConstructor();
            ctor.setAccessible(true);
            return ctor.newInstance();
        } catch (Exception e) {
            return null;
        }
    }

    @Nullable
    private static Object defaultReturn(Class<?> returnType) {
        if (returnType == boolean.class) {
            return false;
        }
        if (returnType == int.class) {
            return 0;
        }
        if (returnType == float.class) {
            return 0.0f;
        }
        if (returnType == double.class) {
            return 0.0d;
        }
        if (returnType == List.class) {
            return List.of();
        }
        return null;
    }
}
