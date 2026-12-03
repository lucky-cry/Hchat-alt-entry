package h.Hchat.hooks.items.conversationgroup

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 分组页列表查找回归：8.0.80 列表字段改名时，必须能从视图树兜底找到 ListView。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NativeGroupListViewFinderTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test
    fun findsListViewAnywhereInViewTree() {
        val root = FrameLayout(context)
        root.addView(LinearLayout(context))
        val list = ListView(context)
        root.addView(list)
        val found = NativeGroupListViewFinder.findInViewTree(root)
        assertEquals(listOf(list), found)
    }

    @Test
    fun findsListsNestedInsideLayouts() {
        val root = FrameLayout(context)
        val container = LinearLayout(context)
        val first = ListView(context)
        val second = ListView(context)
        container.addView(first)
        root.addView(container)
        root.addView(second)
        val found = NativeGroupListViewFinder.findInViewTree(root)
        assertEquals(2, found.size)
        assertTrue(found.contains(first))
        assertTrue(found.contains(second))
    }

    @Test
    fun rootItselfCanBeTheList() {
        val list = ListView(context)
        assertEquals(listOf(list), NativeGroupListViewFinder.findInViewTree(list))
    }

    @Test
    fun noListReturnsEmpty() {
        val root = FrameLayout(context).apply { addView(LinearLayout(context)) }
        assertTrue(NativeGroupListViewFinder.findInViewTree(root).isEmpty())
        assertTrue(NativeGroupListViewFinder.find(null).isEmpty())
    }

    private class FakeRecyclerView(context: Context) : View(context)

    @Test
    fun detectsRecyclerViewByClassName() {
        val root = FrameLayout(context)
        root.addView(FakeRecyclerView(context))
        assertTrue(NativeGroupListViewFinder.hasRecyclerView(FakeFragment(null, root)))
    }

    @Test
    fun noRecyclerViewWhenOnlyLists() {
        val root = FrameLayout(context).apply { addView(ListView(context)) }
        assertTrue(!NativeGroupListViewFinder.hasRecyclerView(FakeFragment(null, root)))
        assertTrue(!NativeGroupListViewFinder.hasRecyclerView(null))
    }

    private class FakeFragment(
        val appbrandMessageLV: ListView?,
        private val view: View?
    ) {
        fun getView(): View? = view
    }

    @Test
    fun fragmentFieldAndViewTreeAreBothScanned() {
        val fieldList = ListView(context)
        val viewList = ListView(context)
        val fragment = FakeFragment(fieldList, viewList)
        val found = NativeGroupListViewFinder.find(fragment)
        assertTrue(found.contains(fieldList))
        assertTrue(found.contains(viewList))
    }
}
