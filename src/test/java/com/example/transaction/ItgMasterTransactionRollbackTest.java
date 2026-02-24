package com.example.transaction;

import static org.assertj.core.api.Assertions.*;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

/**
 * Rollback verification for four cross-db scenarios:
 * 1) itg -> master, master error
 * 2) itg -> master, itg error
 * 3) master -> itg, itg error
 * 4) master -> itg, master error
 */
@SpringJUnitConfig(ItgMasterTransactionRollbackTest.TestConfig.class)
class ItgMasterTransactionRollbackTest {

	public static final String MASTER_JPA_TRANSACTION_MANAGER = "masterJpaTransactionManager";
	public static final String ITG_JPA_TRANSACTION_MANAGER = "itgJpaTransactionManager";

	@Autowired
	private ItgOuterService itgOuterService;

	@Autowired
	private MasterOuterService masterOuterService;

	@Autowired
	@Qualifier(ITG_JPA_TRANSACTION_MANAGER)
	private RecordingTransactionManager itgTransactionManager;

	@Autowired
	@Qualifier(MASTER_JPA_TRANSACTION_MANAGER)
	private RecordingTransactionManager masterTransactionManager;

	@BeforeEach
	void setUp() {
		itgTransactionManager.reset();
		masterTransactionManager.reset();
	}

	/**
	 * itg 트랜잭션내에서 master 트랜잭션 호출, master에서 exception 터짐
	 */
	@Test
	void itgToMaster_masterError_shouldRollbackBoth() {
		assertThatThrownBy(() -> itgOuterService.callMasterAndMasterFails())
			.isInstanceOf(IllegalStateException.class)
			.hasMessage("master fail");

		assertTxCount(itgTransactionManager, 1, 0, 1);
		assertTxCount(masterTransactionManager, 1, 0, 1);
	}

	/**
	 * itg 트랜잭션내에서 master 트랜잭션 호출, itg에서 exception 터짐
	 */
	@Test
	void itgToMaster_itgError_shouldRollbackOnlyItg() {
		assertThatThrownBy(() -> itgOuterService.callMasterThenItgFails())
			.isInstanceOf(IllegalStateException.class)
			.hasMessage("itg fail");

		assertTxCount(itgTransactionManager, 1, 0, 1);
		assertTxCount(masterTransactionManager, 1, 1, 0);
	}

	/**
	 * master 트랜잭션에서 itg 트랜잭션 호출, itg에서 exception 터짐
	 */
	@Test
	void masterToItg_itgError_shouldRollbackBoth() {
		assertThatThrownBy(() -> masterOuterService.callItgAndItgFails())
			.isInstanceOf(IllegalStateException.class)
			.hasMessage("itg fail");

		assertTxCount(masterTransactionManager, 1, 0, 1);
		assertTxCount(itgTransactionManager, 1, 0, 1);
	}

	/**
	 * master 트랜잭션에서 itg 트랜잭션 호출, master에서 exception 터짐
	 */
	@Test
	void masterToItg_masterError_shouldRollbackOnlyMaster() {
		assertThatThrownBy(() -> masterOuterService.callItgThenMasterFails())
			.isInstanceOf(IllegalStateException.class)
			.hasMessage("master fail");

		assertTxCount(masterTransactionManager, 1, 0, 1);
		assertTxCount(itgTransactionManager, 1, 1, 0);
	}

	private void assertTxCount(RecordingTransactionManager manager, int begin, int commit, int rollback) {
		assertThat(manager.getBeginCount()).isEqualTo(begin);
		assertThat(manager.getCommitCount()).isEqualTo(commit);
		assertThat(manager.getRollbackCount()).isEqualTo(rollback);
	}

	@Configuration(proxyBeanMethods = false)
	@EnableTransactionManagement
	static class TestConfig {

		@Bean(ITG_JPA_TRANSACTION_MANAGER)
		RecordingTransactionManager itgJpaTransactionManager() {
			return new RecordingTransactionManager();
		}

		@Bean(MASTER_JPA_TRANSACTION_MANAGER)
		RecordingTransactionManager masterJpaTransactionManager() {
			return new RecordingTransactionManager();
		}

		@Bean
		MasterInnerService masterInnerService() {
			return new MasterInnerService();
		}

		@Bean
		ItgInnerService itgInnerService() {
			return new ItgInnerService();
		}

		@Bean
		ItgOuterService itgOuterService(MasterInnerService masterInnerService) {
			return new ItgOuterService(masterInnerService);
		}

		@Bean
		MasterOuterService masterOuterService(ItgInnerService itgInnerService) {
			return new MasterOuterService(itgInnerService);
		}
	}

	static class ItgOuterService {

		private final MasterInnerService masterInnerService;

		ItgOuterService(MasterInnerService masterInnerService) {
			this.masterInnerService = masterInnerService;
		}

		@Transactional(value = ITG_JPA_TRANSACTION_MANAGER)
		public void callMasterAndMasterFails() {
			masterInnerService.failInMaster();
		}

		@Transactional(value = ITG_JPA_TRANSACTION_MANAGER)
		public void callMasterThenItgFails() {
			masterInnerService.successInMaster();
			throw new IllegalStateException("itg fail");
		}
	}

	static class MasterOuterService {

		private final ItgInnerService itgInnerService;

		MasterOuterService(ItgInnerService itgInnerService) {
			this.itgInnerService = itgInnerService;
		}

		@Transactional(value = MASTER_JPA_TRANSACTION_MANAGER)
		public void callItgAndItgFails() {
			itgInnerService.failInItg();
		}

		@Transactional(value = MASTER_JPA_TRANSACTION_MANAGER)
		public void callItgThenMasterFails() {
			itgInnerService.successInItg();
			throw new IllegalStateException("master fail");
		}
	}

	static class MasterInnerService {

		@Transactional(value = MASTER_JPA_TRANSACTION_MANAGER)
		public void failInMaster() {
			throw new IllegalStateException("master fail");
		}

		@Transactional(value = MASTER_JPA_TRANSACTION_MANAGER)
		public void successInMaster() {
			// no-op
		}
	}

	static class ItgInnerService {

		@Transactional(value = ITG_JPA_TRANSACTION_MANAGER)
		public void failInItg() {
			throw new IllegalStateException("itg fail");
		}

		@Transactional(value = ITG_JPA_TRANSACTION_MANAGER)
		public void successInItg() {
			// no-op
		}
	}

	static class RecordingTransactionManager extends AbstractPlatformTransactionManager {

		private final AtomicInteger beginCount = new AtomicInteger();
		private final AtomicInteger commitCount = new AtomicInteger();
		private final AtomicInteger rollbackCount = new AtomicInteger();

		@Override
		protected Object doGetTransaction() {
			return new Object();
		}

		@Override
		protected void doBegin(Object transaction, TransactionDefinition definition) {
			beginCount.incrementAndGet();
		}

		@Override
		protected void doCommit(DefaultTransactionStatus status) {
			commitCount.incrementAndGet();
		}

		@Override
		protected void doRollback(DefaultTransactionStatus status) {
			rollbackCount.incrementAndGet();
		}

		int getBeginCount() {
			return beginCount.get();
		}

		int getCommitCount() {
			return commitCount.get();
		}

		int getRollbackCount() {
			return rollbackCount.get();
		}

		void reset() {
			beginCount.set(0);
			commitCount.set(0);
			rollbackCount.set(0);
		}
	}
}