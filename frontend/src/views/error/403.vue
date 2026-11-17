<template>
  <div class="error-container">
    <div class="ec-inner">
      <div class="ec-code">403</div>
      <div class="ec-title">访问被拒绝</div>
      <div class="ec-desc">您当前的账号权限不足以访问该模块，请联系系统管理员开通相应权限</div>
      <div class="ec-actions">
        <el-button type="primary" @click="$router.push('/dashboard')">
          <el-icon><House /></el-icon>返回工作台
        </el-button>
        <el-button @click="handleLogout">
          <el-icon><SwitchButton /></el-icon>切换账号
        </el-button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { useRouter } from 'vue-router'
import { useUserStore } from '@/stores/user'
import { ElMessageBox } from 'element-plus'
import { House, SwitchButton } from '@element-plus/icons-vue'

const router = useRouter()
const userStore = useUserStore()

const handleLogout = () => {
  ElMessageBox.confirm('确定要退出当前账号吗？', '提示', {
    confirmButtonText: '退出',
    cancelButtonText: '取消',
    type: 'warning',
  }).then(async () => {
    await userStore.logout()
    router.replace('/login')
  }).catch(() => {})
}
</script>

<style lang="scss" scoped>
.error-container {
  height: 100vh;
  display: flex; align-items: center; justify-content: center;
  background: linear-gradient(180deg, #070c14 0%, #0b1422 100%);
  color: #e6ecf5;
}
.ec-inner { text-align: center; padding: 48px; }
.ec-code {
  font-size: 120px; font-weight: 800; letter-spacing: 0.06em;
  background: linear-gradient(180deg, #ff6b6b 0%, #c0392b 100%);
  -webkit-background-clip: text; background-clip: text; color: transparent;
  text-shadow: 0 0 30px rgba(255, 107, 107, 0.3);
  line-height: 1; margin-bottom: 16px;
}
.ec-title { font-size: 22px; font-weight: 600; margin-bottom: 12px; color: #fff; }
.ec-desc { font-size: 14px; color: #8b9ab0; margin-bottom: 28px; max-width: 360px; }
.ec-actions { display: flex; gap: 12px; justify-content: center; }
</style>
